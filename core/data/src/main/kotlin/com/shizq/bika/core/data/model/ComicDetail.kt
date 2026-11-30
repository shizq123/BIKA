package com.shizq.bika.core.data.model

import com.shizq.bika.core.network.model.ComicData
import com.shizq.bika.core.network.model.RecommendComicDto
import kotlin.time.Clock
import kotlin.time.Instant

/** 漫画详情页展示所需的全部字段。 */
data class ComicDetail(
    val author: String = "",
    val categories: List<String> = listOf(),
    val chineseTeam: String = "",
    val commentsCount: Int = 0,
    /** 上传者（骑士）的用户 id，用于跳转「该骑士上传的本子」 */
    val uploaderId: String = "",
    val description: String = "",
    val epsCount: Int = 0,
    val finished: Boolean = false,
    val id: String = "",
    val isFavourited: Boolean = false,
    val isLiked: Boolean = false,
    val pagesCount: Int = 0,
    val tags: List<String> = listOf(),
    val cover: String = "",
    val title: String = "",
    val totalLikes: Int = 0,
    val totalViews: Int = 0,
    val createdAt: Instant = Clock.System.now(),
    val updatedAt: Instant = Clock.System.now(),
)

/** 详情页「相关推荐」里的一项。 */
data class RecommendedComic(
    val id: String,
    val title: String,
    val coverUrl: String,
    val author: String,
)

internal fun ComicData.toComicDetail(): ComicDetail = ComicDetail(
    author = comic.author,
    categories = comic.categories,
    chineseTeam = comic.chineseTeam,
    commentsCount = comic.commentsCount,
    createdAt = comic.createdAt.toInstantOrEpoch(),
    uploaderId = comic.creator.id,
    description = comic.description,
    epsCount = comic.epsCount,
    finished = comic.finished,
    id = comic.id,
    isFavourited = comic.isFavourite,
    isLiked = comic.isLiked,
    pagesCount = comic.pagesCount,
    tags = comic.tags,
    cover = comic.thumb.originalImageUrl,
    title = comic.title,
    totalLikes = comic.totalLikes,
    totalViews = comic.totalViews,
    updatedAt = comic.updatedAt.toInstantOrEpoch(),
)

internal fun RecommendComicDto.toRecommendedComic(): RecommendedComic = RecommendedComic(
    id = id,
    title = title,
    coverUrl = thumb.originalImageUrl,
    author = author,
)

private fun String.toInstantOrEpoch(): Instant =
    Instant.parseOrNull(this) ?: Instant.DISTANT_PAST
