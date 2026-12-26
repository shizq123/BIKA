package com.shizq.bika.core.download.scheduler

interface DownloadScheduler {

    /** 新任务入队，若已有未完成 Work，则不重复创建 */
    suspend fun enqueue(taskId: String)

    /**
     * 批量入队，所有任务标记为 PENDING 后只触发一次调度分发，
     * 避免逐条入队时 REPLACE 策略反复取消前一次 DispatchWork。
     */
    suspend fun enqueueAll(taskIds: List<String>)

    /** 用户主动恢复，允许替换旧的 backoff / waiting work */
    suspend fun resume(taskId: String)

    /** 用户暂停任务 */
    suspend fun pause(taskId: String)

    /** 用户取消任务 */
    suspend fun cancel(taskId: String)

    /**
     * 仅停止底层 Work，并等待它不再处于 ENQUEUED/RUNNING/BLOCKED。
     * 注意：这个方法不负责更新数据库状态。
     */
    suspend fun cancelAndAwaitStopped(
        taskId: String,
        timeoutMs: Long = 15_000L,
    ): Boolean

    suspend fun restorePendingTasks(limit: Int = Int.MAX_VALUE)

    /**
     * 重置卡死任务：超时无进度的 DOWNLOADING + 所有 WAITING_FOR_NETWORK → PENDING，
     * 并取消旧的底层 Work、重新触发调度。返回被重置的任务数。
     */
    suspend fun resetStuckTasks(): Int

    /** 重置全部 FAILED 任务 → PENDING，返回被重置的数量。 */
    suspend fun resetFailedTasks(): Int

    /** 网络恢复后触发，把 WAITING_FOR_NETWORK 拉回调度 */
    suspend fun onNetworkAvailable()
}