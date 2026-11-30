package com.shizq.bika.core.data.model

import com.shizq.bika.core.database.model.ComicLocalStatusRow

/**
 * 一本漫画在本地的状态：是否收藏、读到哪一话、那一话读完没有。
 *
 * 刻意不带页码：阅读器翻页时每秒写一次进度，但只要没跨过「读完」这条线，
 * 这个对象就与上一次相等，下游的 StateFlow / distinctUntilChanged 会把这次更新吞掉，
 * 列表不会跟着每秒重组一轮。
 *
 * @property furthestChapterOrder 读到的最远章节序号；没有章节进度时为 null
 */
data class ComicLocalStatus(
    val isFavourited: Boolean,
    val epsCount: Int,
    val furthestChapterOrder: Int?,
    val furthestChapterCompleted: Boolean,
)

internal fun List<ComicLocalStatusRow>.toLocalStatusMap(): Map<String, ComicLocalStatus> =
    associate { row ->
        row.comicId to ComicLocalStatus(
            isFavourited = row.isFavourited,
            epsCount = row.epsCount,
            furthestChapterOrder = row.furthestChapterId,
            furthestChapterCompleted = row.furthestChapterCompleted,
        )
    }
