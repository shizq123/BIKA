package com.shizq.bika.core.download.repository

import com.shizq.bika.core.model.download.DownloadErrorCode
import com.shizq.bika.core.download.model.DownloadTask
import kotlinx.coroutines.flow.Flow

interface DownloadTaskRepository {

    fun observeAllTasks(): Flow<List<DownloadTask>>

    fun observeTasksByComic(comicId: String): Flow<List<DownloadTask>>

    fun observeTask(taskId: String): Flow<DownloadTask?>

    suspend fun getTask(taskId: String): DownloadTask?

    suspend fun getSchedulableTasks(limit: Int = Int.MAX_VALUE): List<DownloadTask>

    suspend fun saveTask(task: DownloadTask)

    suspend fun saveTasks(tasks: List<DownloadTask>)

    suspend fun markPending(taskId: String, nextScheduleAt: Long)

    suspend fun markWaitingForNetwork(
        taskId: String,
        errorCode: DownloadErrorCode,
        message: String = "",
    )

    suspend fun markDownloading(taskId: String)

    suspend fun markPaused(taskId: String)

    suspend fun markCanceled(taskId: String, message: String = "")

    suspend fun markFailed(
        taskId: String,
        errorCode: DownloadErrorCode,
        message: String,
        incrementRetryCount: Boolean = true,
    )

    suspend fun markCompleted(
        taskId: String,
        localPath: String,
        totalPages: Int,
    )

    suspend fun updateProgress(
        taskId: String,
        downloadedPages: Int,
        totalPages: Int,
    )

    suspend fun updateLocalPath(taskId: String, localPath: String)

    suspend fun markAsViewed(taskId: String)

    suspend fun bringToTop(taskId: String)

    suspend fun updatePriority(taskId: String, priority: Int)

    suspend fun deleteTask(taskId: String)

    suspend fun resetInterruptedTasks(): Int
    suspend fun countRunningTasks(): Int
    suspend fun countWaitingForNetworkTasks(): Int

    /**
     * 是否还有活跃任务（PENDING / DOWNLOADING / WAITING_FOR_NETWORK）。
     * 单条查询，避免分多次读取时任务状态迁移造成漏计数。
     */
    suspend fun hasSchedulableTasks(): Boolean

    /**
     * 看门狗：把 `updatedAt < staleBefore` 的 DOWNLOADING 任务置为 FAILED（TIMEOUT），
     * 返回被标记的任务（含旧 token，供取消具体 Work）。
     */
    suspend fun markStaleDownloadingTasksFailed(staleBefore: Long, now: Long): List<StaleDownloadingTask>

    /**
     * 重置超时 DOWNLOADING 任务回 PENDING，返回被重置的任务（含旧 token）。
     */
    suspend fun resetStaleDownloadingTasks(staleBefore: Long, now: Long): List<StaleDownloadingTask>

    /** 把全部 FAILED 任务重置回 PENDING，返回受影响行数。 */
    suspend fun resetFailedTasks(now: Long): Int

    suspend fun getDispatchableTasks(
        now: Long,
        limit: Int,
    ): List<DownloadTask>

    suspend fun getNextPendingScheduleAt(now: Long): Long?

    suspend fun tryClaimTask(
        taskId: String,
        workerToken: String,
        maxConcurrent: Int,
    ): ClaimDownloadTaskResult

    suspend fun updateProgressOwned(
        taskId: String,
        workerToken: String,
        downloadedPages: Int,
        totalPages: Int,
    )

    /** 轻量心跳，仅刷新 updatedAt，避免长时间无进度阶段被看门狗误判超时 */
    suspend fun touchTaskOwned(taskId: String, workerToken: String)

    /**
     * Worker 被停止/取消时释放自己持有的 DOWNLOADING 任务回 PENDING。
     * 仅当任务仍为 DOWNLOADING 且 token 匹配时生效。
     */
    suspend fun releaseOwnedDownloadingTask(taskId: String, workerToken: String)

    suspend fun markCompletedOwned(
        taskId: String,
        workerToken: String,
        localPath: String,
        totalPages: Int,
    ): Boolean

    suspend fun markWaitingForNetworkOwned(
        taskId: String,
        workerToken: String,
        errorCode: DownloadErrorCode,
        message: String,
    ): Boolean

    suspend fun requeueRecoverableOwned(
        taskId: String,
        workerToken: String,
        nextScheduleAt: Long,
        errorCode: DownloadErrorCode,
        message: String,
    ): Boolean

    suspend fun markFailedOwned(
        taskId: String,
        workerToken: String,
        errorCode: DownloadErrorCode,
        message: String,
        incrementRetryCount: Boolean,
    ): Boolean

    suspend fun requeueWaitingForNetworkTasks(now: Long): Int
}