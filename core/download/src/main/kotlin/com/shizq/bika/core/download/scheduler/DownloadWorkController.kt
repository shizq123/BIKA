package com.shizq.bika.core.download.scheduler

/**
 * 下载相关的 WorkManager 操作封装。
 *
 * 所有入队/取消方法都是挂起函数并**等待 WorkManager 接受操作**（不等下游 Worker 执行完），
 * 失败时抛出异常，由调用方决定是否返回 `Result.retry()`，避免“入队失败但当前 Worker 已报成功”
 * 导致调度链断掉。
 */
interface DownloadWorkController {
    suspend fun enqueueTaskWork(taskId: String, replace: Boolean = false)
    suspend fun cancelTaskWork(taskId: String)

    /**
     * 按认领时写入的 `worker_token`（即章节 WorkRequest 的 UUID）精确取消旧 Work。
     * token 无效/为空（历史行）时跳过取消，不按章节名猜测新 Work 的身份。
     */
    suspend fun cancelTaskWorkByToken(taskId: String, workerToken: String?)

    /**
     * 提交一次即时调度（NOW）。
     *
     * unique work 名与延迟唤醒不同，用 `APPEND_OR_REPLACE`：已有调度在跑时排在其后，
     * 既不丢唤醒，也不取消正在执行的调度。
     */
    suspend fun requestDispatchNow()

    /**
     * 预约约 60 秒后的延迟唤醒（TICK）。
     *
     * 用 `REPLACE` 重置计时器：只影响 TICK 自己，不会停掉正在执行的 NOW。
     * TICK 到点只提交一次 [requestDispatchNow]，不做任何业务逻辑。
     */
    suspend fun armDispatchTick()

    suspend fun cancelTaskAndAwaitStopped(
        taskId: String,
        timeoutMs: Long = 15_000L,
    ): Boolean
}
