package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.PagedResult
import com.shizq.bika.core.data.model.RecommendedComic
import com.shizq.bika.core.data.model.User
import com.shizq.bika.core.data.model.asExternalModel
import com.shizq.bika.core.data.model.toComicDetail
import com.shizq.bika.core.data.model.toPagedResult
import com.shizq.bika.core.data.model.toRecommendedComic
import com.shizq.bika.core.model.ComicSummary
import com.shizq.bika.core.model.SortOrder
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.model.ComicResource
import jakarta.inject.Inject

class NetworkComicsRepository @Inject constructor(
    private val network: BikaDataSource,
) : ComicsRepository {

    override suspend fun getChannelComics(channel: String, sort: SortOrder, page: Int) =
        network.searchComics(topic = channel, sort = sort, page = page).toPage()

    override suspend fun getKnightComics(knightId: String, sort: SortOrder, page: Int) =
        network.searchComics(knightId = knightId, sort = sort, page = page).toPage()

    override suspend fun searchComics(keyword: String, sort: SortOrder, page: Int) =
        network.advancedSearch(
            content = keyword,
            categories = emptyList(),
            sort = sort,
            page = page,
        ).toPage()

    override suspend fun getFavouriteComics(sort: SortOrder, page: Int) =
        network.getFavouriteComics(sort, page).toPage()

    override suspend fun getRecentComics(page: Int) =
        network.searchComics(sort = SortOrder.NEWEST, page = page).toPage()

    override suspend fun getCollectionComics(): List<ComicSummary> =
        network.getCollections().collections.firstOrNull()?.comics.orEmpty()

    override suspend fun getRandomComics(): List<ComicSummary> =
        network.getRandomComics().comics

    override suspend fun getLeaderboard(period: LeaderboardPeriod): List<ComicSummary> =
        network.getLeaderboard(period.apiValue).comics

    override suspend fun getKnightLeaderboard(): List<User> =
        network.getKnightLeaderboard().users.map { it.asExternalModel() }

    override suspend fun getHotKeywords(): List<String> =
        network.getKeywords().keywords

    override suspend fun getComicDetail(comicId: String): ComicDetail =
        network.getComicDetails(comicId).toComicDetail()

    override suspend fun getRecommendations(comicId: String): List<RecommendedComic> =
        network.getRecommendations(comicId).comics.map { it.toRecommendedComic() }

    override suspend fun toggleLike(comicId: String): Boolean? =
        when (network.toggleComicLike(comicId).action) {
            ACTION_LIKE -> true
            ACTION_UNLIKE -> false
            else -> null
        }

    override suspend fun toggleFavourite(comicId: String): Boolean? =
        when (network.toggleComicFavourite(comicId).action) {
            ACTION_FAVOURITE -> true
            ACTION_UN_FAVOURITE -> false
            else -> null
        }

    private fun ComicResource.toPage(): PagedResult<ComicSummary> = comics.toPagedResult { it }

    /** 服务端约定的周期参数值 */
    private val LeaderboardPeriod.apiValue: String
        get() = when (this) {
            LeaderboardPeriod.Day -> "H24"
            LeaderboardPeriod.Week -> "D7"
            LeaderboardPeriod.Month -> "D30"
        }

    private companion object {
        const val ACTION_LIKE = "like"
        const val ACTION_UNLIKE = "unlike"
        const val ACTION_FAVOURITE = "favourite"
        const val ACTION_UN_FAVOURITE = "un_favourite"
    }
}
