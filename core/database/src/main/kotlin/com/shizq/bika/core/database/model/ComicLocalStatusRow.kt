package com.shizq.bika.core.database.model

/**
 * 列表卡片所需的本地状态，每本有历史记录的漫画一行。
 *
 * 只带「收藏」与「读到的最远章节」，对应 [com.shizq.bika.core.database.dao.ReadingHistoryDao.observeComicLocalStatuses]。
 * 列表页不需要每本漫画的全部章节进度，用 [DetailedHistory] 会把整张
 * chapterProgress 表读出来建对象。
 *
 * @property furthestChapterId 读到的最远章节序号；只有详情访问记录、没有章节进度时为 null
 * @property furthestCurrentPage 最远章节的当前页；[furthestChapterId] 为 null 时为 null
 * @property furthestPageCount 最远章节的总页数；[furthestChapterId] 为 null 时为 null
 */
data class ComicLocalStatusRow(
    val comicId: String,
    val isFavourited: Boolean,
    val epsCount: Int,
    val furthestChapterId: Int?,
    val furthestCurrentPage: Int?,
    val furthestPageCount: Int?,
) {
    /** 最远章节是否已读完，判定规则与 [ChapterProgressEntity.isCompleted] 相同。 */
    val furthestChapterCompleted: Boolean
        get() = furthestCurrentPage != null && furthestPageCount != null &&
            isChapterCompleted(currentPage = furthestCurrentPage, pageCount = furthestPageCount)
}
