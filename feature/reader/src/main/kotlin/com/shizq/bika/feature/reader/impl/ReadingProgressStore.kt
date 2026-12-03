package com.shizq.bika.feature.reader.impl

import com.shizq.bika.core.data.model.isChapterFinished
import com.shizq.bika.core.data.paging.ChapterMeta
import com.shizq.bika.core.data.repository.HistoryPlaceholder
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private val logger = KotlinLogging.logger("ReaderProgress")

/**
 * 将阅读进度持久化到本地历史。
 *
 * [store] 是挂起函数，写库在 IO 调度器上完成，不阻塞调用线程；
 * 任何写库异常都会当场捕获并以返回值告知调用方。
 */
@Singleton
class ReadingProgressStore @Inject constructor(
    private val readingHistory: ReadingHistoryRepository,
    private val downloadTaskRepository: DownloadTaskRepository,
) {
    /**
     * @return 写库是否成功
     */
    suspend fun store(
        comicId: String,
        chapterOrder: Int,
        meta: ChapterMeta?,
        pageIndex: Int
    ): Boolean {
        if (comicId.isEmpty()) {
            logger.warn { "跳过保存: comicId 为空 章节=$chapterOrder 页=$pageIndex" }
            return false
        }
        // meta 为 null 时（ChapterMetaLoaded 还未到达），用 totalImages=0 占位保存。
        // 恢复时 pageCount=0 → 条件 pageCount>0 为 false → 直接用 currentPage，不会误判为已看完。
        val effectiveMeta = meta ?: ChapterMeta(title = "", totalImages = 0)
        return try {
            withContext(Dispatchers.IO) {
                storeInternal(comicId, chapterOrder, effectiveMeta, pageIndex)
            }
            logger.debug { "进度已落库: comic=$comicId 章节=$chapterOrder 页=$pageIndex/${effectiveMeta.totalImages}" }
            true
        } catch (e: Exception) {
            logger.error(e) { "进度落库失败: comic=$comicId 章节=$chapterOrder 页=$pageIndex" }
            false
        }
    }

    private suspend fun storeInternal(
        comicId: String,
        chapterOrder: Int,
        meta: ChapterMeta,
        pageIndex: Int
    ) {
        val taskId = "${comicId}_$chapterOrder"
        readingHistory.saveChapterProgress(
            comicId = comicId,
            chapterOrder = chapterOrder,
            currentPage = pageIndex,
            pageCount = meta.totalImages,
            // 历史条目不存在时才会被调用（如离线直接打开下载章节）：
            // 用下载任务里的标题和封面建一条占位历史
            placeholder = {
                val task = downloadTaskRepository.observeTask(taskId).first()
                HistoryPlaceholder(
                    title = task?.comicTitle ?: meta.title.ifEmpty { "Comic $comicId" },
                    coverUrl = task?.coverUrl ?: "",
                )
            },
        )

        // 如果看完，则同步将该章节的下载任务标记为已查看
        if (isChapterFinished(currentPage = pageIndex, pageCount = meta.totalImages)) {
            downloadTaskRepository.markAsViewed(taskId)
        }
    }
}
