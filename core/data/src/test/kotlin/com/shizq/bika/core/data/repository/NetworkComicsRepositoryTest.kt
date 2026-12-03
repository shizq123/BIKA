package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.PagedResult
import com.shizq.bika.core.data.model.nextPageKey
import com.shizq.bika.core.model.SortOrder
import com.shizq.bika.core.network.BikaDataSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/**
 * 漫画仓储把展现层的调用翻译成请求、把响应翻译成 data 层模型。
 *
 * 展现层不再接触网络数据源，这里是唯一能看到「请求长什么样」的地方，
 * 所以对着假的 HTTP 引擎检查实际发出的路径与参数。
 */
class NetworkComicsRepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()

    private fun repository(responseBody: String): ComicsRepository {
        val engine = MockEngine { request ->
            requests += request
            respond(responseBody, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = HttpClient(engine) {
            defaultRequest {
                url("https://api.invalid/")
                contentType(ContentType.Application.Json)
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; coerceInputValues = true })
            }
        }
        return NetworkComicsRepository(BikaDataSource(client))
    }

    private fun comicsPage(vararg ids: String, pages: Int = 3, total: Int = 50): String {
        // thumb 是 ComicSummary 唯一没有默认值的字段
        val docs = ids.joinToString(",") { """{"_id":"$it","title":"T $it","thumb":{}}""" }
        return """{"comics":{"total":$total,"limit":20,"page":1,"pages":$pages,"docs":[$docs]}}"""
    }

    @Test
    fun `频道列表按主题参数查询并带出分页信息`() = runTest {
        val result = repository(comicsPage("a", "b")).getChannelComics("同人", SortOrder.NEWEST, page = 2)

        assertEquals(listOf("a", "b"), result.items.map { it.id })
        assertEquals(3, result.totalPages)
        assertEquals(50, result.totalCount)
        val url = requests.single().url
        assertEquals("同人", url.parameters["c"])
        assertEquals(SortOrder.NEWEST.value, url.parameters["s"])
        assertEquals("2", url.parameters["page"])
    }

    @Test
    fun `骑士列表按用户 id 查询而不是昵称关键词`() = runTest {
        repository(comicsPage("a")).getKnightComics("knight-id", SortOrder.NEWEST, page = 1)

        val url = requests.single().url
        assertEquals("knight-id", url.parameters["ca"])
        // 不能落到关键词相关的参数上：昵称搜索也会有结果，但与该骑士无关
        assertNull(url.parameters["c"])
        assertNull(url.parameters["a"])
    }

    @Test
    fun `最近更新固定按最新排序`() = runTest {
        repository(comicsPage("a")).getRecentComics(page = 4)

        val url = requests.single().url
        assertEquals(SortOrder.NEWEST.value, url.parameters["s"])
        assertEquals("4", url.parameters["page"])
    }

    @Test
    fun `排行榜周期映射到服务端约定的参数值`() = runTest {
        val repository = repository("""{"comics":[]}""")

        repository.getLeaderboard(LeaderboardPeriod.Day)
        repository.getLeaderboard(LeaderboardPeriod.Week)
        repository.getLeaderboard(LeaderboardPeriod.Month)

        assertEquals(listOf("H24", "D7", "D30"), requests.map { it.url.parameters["tt"] })
    }

    @Test
    fun `点赞与收藏的动作字符串翻译成布尔 未识别的动作为空`() = runTest {
        assertEquals(true, repository("""{"action":"like"}""").toggleLike("c"))
        assertEquals(false, repository("""{"action":"unlike"}""").toggleLike("c"))
        assertNull(repository("""{"action":"something-new"}""").toggleLike("c"))

        assertEquals(true, repository("""{"action":"favourite"}""").toggleFavourite("c"))
        assertEquals(false, repository("""{"action":"un_favourite"}""").toggleFavourite("c"))
        assertNull(repository("""{"action":"like"}""").toggleFavourite("c"))
    }

    @Test
    fun `没有合集时返回空列表`() = runTest {
        assertEquals(emptyList(), repository("""{"collections":[]}""").getCollectionComics())
    }

    @Test
    fun `详情带出上传者 id 并容忍非法时间`() = runTest {
        val detail = repository(
            """{"comic":{"_id":"c1","title":"标题","_creator":{"_id":"uploader-9"},"created_at":"not-a-date"}}""",
        ).getComicDetail("c1")

        assertEquals("c1", detail.id)
        assertEquals("uploader-9", detail.uploaderId)
        assertEquals(Instant.DISTANT_PAST, detail.createdAt)
    }

    // ── 分页终止规则（展现层的分页源都依赖它）──────────────────────────────

    private fun page(itemCount: Int, totalPages: Int) =
        PagedResult(items = List(itemCount) { it }, totalPages = totalPages, totalCount = 0)

    @Test
    fun `中间页返回下一页`() {
        assertEquals(3, page(itemCount = 20, totalPages = 5).nextPageKey(requestedPage = 2))
    }

    @Test
    fun `末页终止`() {
        assertNull(page(itemCount = 20, totalPages = 5).nextPageKey(requestedPage = 5))
    }

    @Test
    fun `空页立即终止即使总页数虚高`() {
        // 只看 totalPages 的话，一旦它虚高，Paging 会对着空页一路 append
        assertNull(page(itemCount = 0, totalPages = 99).nextPageKey(requestedPage = 2))
    }

    @Test
    fun `以请求页码而非响应页码计算下一页`() {
        // 服务端对超范围请求会 clamp 页码；用请求页码才不会原地打转
        assertNull(page(itemCount = 20, totalPages = 5).nextPageKey(requestedPage = 9))
    }
}
