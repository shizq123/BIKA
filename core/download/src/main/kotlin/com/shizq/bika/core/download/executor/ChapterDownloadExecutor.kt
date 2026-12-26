package com.shizq.bika.core.download.executor

import com.shizq.bika.core.download.model.DownloadTask

interface ChapterDownloadExecutor {
    /**
     * @param onProgress 可选进度回调：每次进度成功落库后触发，参数为（已下载页数, 总页数）。
     *                   默认 null，保持既有调用方兼容。
     */
    suspend fun execute(
        task: DownloadTask,
        workerToken: String,
        onProgress: (suspend (downloadedPages: Int, totalPages: Int) -> Unit)? = null,
    ): ChapterDownloadResult
}
