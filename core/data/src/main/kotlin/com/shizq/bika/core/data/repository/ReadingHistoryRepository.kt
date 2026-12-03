package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.ChapterProgress
import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.data.model.DetailedReadingHistory
import kotlinx.coroutines.flow.Flow

/**
 * 本地阅读历史与章节进度的唯一入口。
 *
 * 展现层此前直接注入 Room 的 DAO 并操作实体；现在一律经由这里，
 * 拿到的是 data 层模型，看不到表结构。
 */
interface ReadingHistoryRepository {
    /**
     * 全部历史记录连同各自的章节进度，按最后交互时间倒序。
     *
     * 只给历史页用：每次变化都会读出整张历史表与全部章节进度。
     * 列表页只需要「收藏 / 读到哪」时用 [comicLocalStatuses]。
     */
    val histories: Flow<List<DetailedReadingHistory>>

    /**
     * `comicId -> 本地状态` 的映射，供列表卡片 O(1) 查找。
     *
     * 映射里不含页码，阅读器每秒一次的进度写入只要没改变
     * 「读到哪一话 / 读完没有」，这个流就不会发射新值。
     */
    val comicLocalStatuses: Flow<Map<String, ComicLocalStatus>>

    /** 所有漫画的章节进度，按 comicId 分组。 */
    val chapterProgressByComic: Flow<Map<String, List<ChapterProgress>>>

    /** 某本漫画已读过的章节进度。 */
    fun observeChapterProgress(comicId: String): Flow<List<ChapterProgress>>

    /** 某一章的阅读进度；从未读过时为 null。 */
    suspend fun getChapterProgress(comicId: String, chapterOrder: Int): ChapterProgress?

    /** 记录一次详情页访问：用最新的详情信息新建或覆盖该漫画的历史条目。 */
    suspend fun recordVisit(comicId: String, detail: ComicDetail)

    /** 同步本地历史里的收藏标记；该漫画没有历史条目时不做任何事。 */
    suspend fun setFavourited(comicId: String, isFavourited: Boolean)

    /**
     * 保存章节进度，并刷新该漫画的最后阅读时间。
     *
     * @param placeholder 该漫画还没有历史条目时（例如离线直接打开已下载的章节）调用，
     *   用它提供的标题与封面先建一条占位历史——章节进度以历史条目为外键，不能单独存在
     */
    suspend fun saveChapterProgress(
        comicId: String,
        chapterOrder: Int,
        currentPage: Int,
        pageCount: Int,
        placeholder: suspend () -> HistoryPlaceholder,
    )

    /** 删除一本漫画的历史，其章节进度一并删除。 */
    suspend fun deleteHistory(comicId: String)

    /** 清空全部历史与章节进度。 */
    suspend fun clearHistories()
}

/** 新建占位历史条目所需的最少信息。 */
data class HistoryPlaceholder(
    val title: String,
    val coverUrl: String,
)
