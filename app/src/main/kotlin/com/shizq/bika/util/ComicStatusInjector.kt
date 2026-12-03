package com.shizq.bika.util

import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.model.ComicReadingStatus
import com.shizq.bika.core.model.ComicSummary

/** 将本地收藏状态与阅读进度注入漫画列表。 */
fun List<ComicSummary>.injectLocalStatus(statusByComicId: Map<String, ComicLocalStatus>): List<ComicSummary> {
    if (statusByComicId.isEmpty() && none { it.readingStatus != null }) return this
    return map { it.injectFromHistoryMap(statusByComicId) }
}

/**
 * 为单个漫画注入本地收藏状态与阅读状态。
 *
 * 本地没有记录时保留网络返回的收藏状态，但清掉阅读状态：记录被删除后，
 * 卡片上不该还留着旧的「已读完」标签。
 */
fun ComicSummary.injectFromHistoryMap(
    statusByComicId: Map<String, ComicLocalStatus>,
): ComicSummary {
    val local = statusByComicId[id]
        ?: return if (readingStatus == null) this else copy(readingStatus = null)
    val effectiveEpsCount = if (epsCount > 0) epsCount else local.epsCount
    val status = resolveReadingStatus(
        episodeCount = effectiveEpsCount,
        furthestChapterOrder = local.furthestChapterOrder,
        furthestChapterCompleted = local.furthestChapterCompleted,
    )
    return copy(
        isFavourited = local.isFavourited,
        readingStatus = status,
    )
}

/**
 * 根据作品总章节数与读到的最远章节解析阅读状态。
 * 以「最远章节」而非「最近阅读的章节」为准，所以重读较早章节不会让状态降级。
 */
internal fun resolveReadingStatus(
    episodeCount: Int,
    furthestChapterOrder: Int?,
    furthestChapterCompleted: Boolean,
): ComicReadingStatus? {
    if (furthestChapterOrder == null) return null
    return when {
        episodeCount <= 0 -> ComicReadingStatus.Read
        furthestChapterOrder < episodeCount -> ComicReadingStatus.HasUpdates
        furthestChapterCompleted -> ComicReadingStatus.Completed
        else -> ComicReadingStatus.Read
    }
}
