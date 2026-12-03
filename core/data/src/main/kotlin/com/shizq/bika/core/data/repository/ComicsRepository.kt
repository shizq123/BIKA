package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.PagedResult
import com.shizq.bika.core.data.model.RecommendedComic
import com.shizq.bika.core.data.model.User
import com.shizq.bika.core.model.ComicSummary
import com.shizq.bika.core.model.SortOrder

/** 排行榜的统计周期。 */
enum class LeaderboardPeriod { Day, Week, Month }

/**
 * 漫画内容的数据入口：各类列表、排行榜、详情与点赞收藏。
 *
 * 展现层只依赖这个接口，不直接接触网络数据源与它的 DTO。
 * 失败时抛出原始异常，由调用方决定如何呈现（分页源转 LoadResult.Error，状态机转错误态）。
 */
interface ComicsRepository {
    suspend fun getChannelComics(channel: String, sort: SortOrder, page: Int): PagedResult<ComicSummary>

    /**
     * 某位骑士上传的本子。必须传骑士的用户 id，不能传昵称——
     * 昵称搜索通常也能返回结果，只是结果与该骑士无关，属于不会报错的静默错误。
     */
    suspend fun getKnightComics(knightId: String, sort: SortOrder, page: Int): PagedResult<ComicSummary>

    suspend fun searchComics(keyword: String, sort: SortOrder, page: Int): PagedResult<ComicSummary>

    suspend fun getFavouriteComics(sort: SortOrder, page: Int): PagedResult<ComicSummary>

    suspend fun getRecentComics(page: Int): PagedResult<ComicSummary>

    /** 「本子妹推荐」等合集里的漫画；没有合集时为空列表。 */
    suspend fun getCollectionComics(): List<ComicSummary>

    suspend fun getRandomComics(): List<ComicSummary>

    suspend fun getLeaderboard(period: LeaderboardPeriod): List<ComicSummary>

    suspend fun getKnightLeaderboard(): List<User>

    suspend fun getHotKeywords(): List<String>

    suspend fun getComicDetail(comicId: String): ComicDetail

    suspend fun getRecommendations(comicId: String): List<RecommendedComic>

    /**
     * 切换点赞。
     * @return 切换后的点赞状态；服务端返回了无法识别的动作时为 null，调用方应保持原状态
     */
    suspend fun toggleLike(comicId: String): Boolean?

    /**
     * 切换收藏。只改服务端；本地历史里的收藏标记由调用方通过
     * [ReadingHistoryRepository.setFavourited] 同步。
     * @return 切换后的收藏状态；服务端返回了无法识别的动作时为 null，调用方应保持原状态
     */
    suspend fun toggleFavourite(comicId: String): Boolean?
}
