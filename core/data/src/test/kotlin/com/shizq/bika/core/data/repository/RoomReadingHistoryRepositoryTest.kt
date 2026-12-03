package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.isCompleted
import com.shizq.bika.core.database.dao.ReadingHistoryDao
import com.shizq.bika.core.database.model.ChapterProgressEntity
import com.shizq.bika.core.database.model.ComicLocalStatusRow
import com.shizq.bika.core.database.model.DetailedHistory
import com.shizq.bika.core.database.model.ReadingHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * 阅读历史仓储的写入规则与模型映射。
 *
 * 这些规则原先散在各个 ViewModel / 状态机里直接操作 DAO；收进仓储后在这里钉住，
 * 尤其是「章节进度以历史条目为外键，没有历史时必须先建占位条目」这一条——
 * 顺序写反会在真实数据库上触发外键冲突，进度静默丢失。
 */
class RoomReadingHistoryRepositoryTest {

    private val dao = InMemoryReadingHistoryDao()
    private val repository = RoomReadingHistoryRepository(dao)

    @Test
    fun `没有历史条目时先用占位信息建条目再写进度`() = runTest {
        var placeholderCalls = 0

        repository.saveChapterProgress(
            comicId = "c1",
            chapterOrder = 2,
            currentPage = 5,
            pageCount = 20,
            placeholder = {
                placeholderCalls++
                HistoryPlaceholder(title = "离线漫画", coverUrl = "file:///cover.jpg")
            },
        )

        assertEquals(1, placeholderCalls)
        val history = dao.histories.value.getValue("c1")
        assertEquals("离线漫画", history.title)
        assertEquals("file:///cover.jpg", history.coverUrl)
        assertEquals(listOf("upsertHistory:c1", "upsertChapterProgress:c1/2"), dao.writes)

        val progress = repository.getChapterProgress("c1", 2)!!
        assertEquals(5, progress.currentPage)
        assertEquals(20, progress.pageCount)
    }

    @Test
    fun `已有历史条目时不调用占位回调也不覆盖条目`() = runTest {
        repository.recordVisit("c1", ComicDetail(title = "真实标题", author = "作者", epsCount = 9))
        dao.writes.clear()

        repository.saveChapterProgress(
            comicId = "c1",
            chapterOrder = 1,
            currentPage = 3,
            pageCount = 10,
            placeholder = { error("已有历史条目，不该去查占位信息") },
        )

        val history = dao.histories.value.getValue("c1")
        assertEquals("真实标题", history.title)
        assertEquals(9, history.epsCount)
        assertEquals(listOf("upsertChapterProgress:c1/1"), dao.writes)
    }

    @Test
    fun `记录详情访问时写入详情里的全部字段`() = runTest {
        repository.recordVisit(
            comicId = "c1",
            detail = ComicDetail(
                title = "标题",
                author = "作者",
                cover = "https://img/cover",
                categories = listOf("同人", "全彩"),
                pagesCount = 120,
                epsCount = 4,
                finished = true,
                totalLikes = 77,
                isFavourited = true,
            ),
        )

        val history = dao.histories.value.getValue("c1")
        assertEquals("标题", history.title)
        assertEquals("作者", history.author)
        assertEquals("https://img/cover", history.coverUrl)
        assertEquals(listOf("同人", "全彩"), history.categories)
        assertEquals(120, history.pagesCount)
        assertEquals(4, history.epsCount)
        assertTrue(history.finished)
        assertEquals(77, history.totalLikes)
        assertTrue(history.isFavourited)
    }

    @Test
    fun `同步收藏标记只影响已有条目`() = runTest {
        repository.recordVisit("c1", ComicDetail(title = "标题"))

        repository.setFavourited("c1", true)
        repository.setFavourited("missing", true)

        assertTrue(dao.histories.value.getValue("c1").isFavourited)
        assertFalse("missing" in dao.histories.value)
    }

    @Test
    fun `章节进度按章节序号查找且未读过的章节返回空`() = runTest {
        repository.recordVisit("c1", ComicDetail(title = "标题"))
        repository.saveChapterProgress("c1", chapterOrder = 3, currentPage = 18, pageCount = 20) { error("unused") }

        val read = repository.getChapterProgress("c1", 3)!!
        assertEquals(3, read.chapterNumber)
        assertTrue(read.isCompleted, "读到最后 3 页以内算读完")
        assertNull(repository.getChapterProgress("c1", 4))
        assertNull(repository.getChapterProgress("other", 3))
    }

    @Test
    fun `全部章节进度按漫画分组`() = runTest {
        repository.recordVisit("a", ComicDetail(title = "A"))
        repository.recordVisit("b", ComicDetail(title = "B"))
        repository.saveChapterProgress("a", 1, 1, 10) { error("unused") }
        repository.saveChapterProgress("a", 2, 1, 10) { error("unused") }
        repository.saveChapterProgress("b", 5, 1, 10) { error("unused") }

        val grouped = repository.chapterProgressByComic.first()

        assertEquals(setOf("a", "b"), grouped.keys)
        assertEquals(listOf(1, 2), grouped.getValue("a").map { it.chapterNumber })
        assertEquals(listOf(5), grouped.getValue("b").map { it.chapterNumber })
    }

    @Test
    fun `同一话内翻页不让本地状态映射重新发射`() = runTest {
        // 阅读器每秒写一次进度。映射不含页码，下游列表才不会跟着每秒重组
        dao.statusRows.value = listOf(statusRow(page = 3))
        val emissions = mutableListOf<Int?>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.comicLocalStatuses
                .map { it.getValue("c1").furthestChapterOrder }
                .toList(emissions)
        }

        dao.statusRows.value = listOf(statusRow(page = 4))
        dao.statusRows.value = listOf(statusRow(page = 9))
        assertEquals(1, emissions.size, "页码变化不该产生新的映射")

        // 跨过「读完」这条线才算状态变化
        dao.statusRows.value = listOf(statusRow(page = 18))
        assertEquals(2, emissions.size)

        job.cancel()
    }

    @Test
    fun `删除与清空`() = runTest {
        repository.recordVisit("a", ComicDetail(title = "A"))
        repository.recordVisit("b", ComicDetail(title = "B"))

        repository.deleteHistory("a")
        assertEquals(setOf("b"), dao.histories.value.keys)

        repository.clearHistories()
        assertTrue(dao.histories.value.isEmpty())
    }

    private fun statusRow(page: Int) = ComicLocalStatusRow(
        comicId = "c1",
        isFavourited = false,
        epsCount = 5,
        furthestChapterId = 2,
        furthestCurrentPage = page,
        furthestPageCount = 20,
    )
}

/** 行为与 Room DAO 一致的内存实现：进度以历史条目为外键，删除历史时级联删除进度。 */
private class InMemoryReadingHistoryDao : ReadingHistoryDao {
    val histories = MutableStateFlow<Map<String, ReadingHistoryEntity>>(emptyMap())
    val progress = MutableStateFlow<List<ChapterProgressEntity>>(emptyList())
    val statusRows = MutableStateFlow<List<ComicLocalStatusRow>>(emptyList())

    /** 写操作的发生顺序，用于断言「先建历史、再写进度」 */
    val writes = mutableListOf<String>()

    override suspend fun upsertHistory(history: ReadingHistoryEntity) {
        writes += "upsertHistory:${history.id}"
        histories.value = histories.value + (history.id to history)
    }

    override suspend fun upsertHistories(histories: List<ReadingHistoryEntity>) =
        histories.forEach { upsertHistory(it) }

    override suspend fun deleteHistory(history: ReadingHistoryEntity) = deleteHistoryById(history.id)

    override suspend fun deleteHistoryById(id: String) {
        histories.value = histories.value - id
        progress.value = progress.value.filterNot { it.historyId == id }
    }

    override suspend fun clearAllHistories() {
        histories.value = emptyMap()
        progress.value = emptyList()
    }

    override suspend fun upsertChapterProgress(progress: ChapterProgressEntity) {
        check(progress.historyId in histories.value) {
            "FOREIGN KEY constraint failed: 章节进度的历史条目 ${progress.historyId} 不存在"
        }
        writes += "upsertChapterProgress:${progress.historyId}/${progress.chapterId}"
        this.progress.value = this.progress.value
            .filterNot { it.historyId == progress.historyId && it.chapterId == progress.chapterId } + progress
    }

    override suspend fun upsertChapterProgressList(progressList: List<ChapterProgressEntity>) =
        progressList.forEach { upsertChapterProgress(it) }

    override fun getDetailedHistories(): Flow<List<DetailedHistory>> =
        histories.map { map -> map.values.map { detailed(it) } }

    override fun observeComicLocalStatuses(): Flow<List<ComicLocalStatusRow>> = statusRows

    override fun getLatestDetailedHistory(): Flow<DetailedHistory?> =
        histories.map { map -> map.values.maxByOrNull { it.lastInteractionAt }?.let { detailed(it) } }

    override suspend fun getDetailedHistoryById(id: String): DetailedHistory? =
        histories.value[id]?.let { detailed(it) }

    override suspend fun updateLastReadAt(id: String, newTimestamp: Instant): Int {
        val existing = histories.value[id] ?: return 0
        histories.value = histories.value + (id to existing.copy(lastInteractionAt = newTimestamp))
        return 1
    }

    override suspend fun updateIsFavourited(id: String, isFavourited: Boolean): Int {
        val existing = histories.value[id] ?: return 0
        histories.value = histories.value + (id to existing.copy(isFavourited = isFavourited))
        return 1
    }

    override fun getChapterProgressByComic(comicId: String): Flow<List<ChapterProgressEntity>> =
        progress.map { list -> list.filter { it.historyId == comicId } }

    override fun getAllChapterProgress(): Flow<List<ChapterProgressEntity>> = progress

    private fun detailed(history: ReadingHistoryEntity) = DetailedHistory(
        history = history,
        progressList = progress.value.filter { it.historyId == history.id },
    )
}
