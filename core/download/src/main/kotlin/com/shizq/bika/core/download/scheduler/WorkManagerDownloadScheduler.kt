package com.shizq.bika.core.download.scheduler

import android.util.Log
import com.shizq.bika.core.model.download.DownloadStatus
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import com.shizq.bika.core.download.worker.DownloadWorkSpec
import jakarta.inject.Inject
import kotlinx.coroutines.delay
import jakarta.inject.Singleton

@Singleton
class WorkManagerDownloadScheduler @Inject constructor(
    private val repository: DownloadTaskRepository,
    private val workController: DownloadWorkController,
) : DownloadScheduler {

    // 不可调度的终态，重复校验时统一引用
    private val terminalStatuses = setOf(DownloadStatus.COMPLETED, DownloadStatus.CANCELED)

    companion object {
        /** 超时看门狗阈值：DOWNLOADING 超过该时长无进度更新视为卡死 */
        const val STALE_TIMEOUT_MS = DownloadWorkSpec.STALE_TIMEOUT_MS

        private const val TAG = "DownloadScheduler"
        private const val WAKE_ATTEMPTS = 2
        private const val WAKE_RETRY_DELAY_MS = 300L
    }

    override suspend fun enqueue(taskId: String) {
        markPendingAndDispatch(taskId, cancelExistingWork = false)
    }

    override suspend fun enqueueAll(taskIds: List<String>) {
        if (taskIds.isEmpty()) return
        val now = System.currentTimeMillis()
        taskIds.forEach { taskId ->
            val task = repository.getTask(taskId) ?: return@forEach
            if (task.status in terminalStatuses) return@forEach
            repository.markPending(taskId = taskId, nextScheduleAt = now)
        }
        // 所有任务标记完成后只提交一次即时调度
        wakeDispatch()
    }

    override suspend fun resume(taskId: String) {
        markPendingAndDispatch(taskId, cancelExistingWork = true)
    }

    override suspend fun pause(taskId: String) {
        val task = repository.getTask(taskId) ?: return
        if (task.status == DownloadStatus.PAUSED || task.status in terminalStatuses) return
        repository.markPaused(taskId)
        cancelTaskWorkSafely(taskId)
        wakeDispatch()
    }

    override suspend fun cancel(taskId: String) {
        val task = repository.getTask(taskId) ?: return
        if (task.status in terminalStatuses) return
        repository.markCanceled(taskId = taskId, message = "用户取消下载")
        cancelTaskWorkSafely(taskId)
        wakeDispatch()
    }

    override suspend fun cancelAndAwaitStopped(taskId: String, timeoutMs: Long): Boolean {
        val stopped = workController.cancelTaskAndAwaitStopped(taskId, timeoutMs)
        if (stopped) wakeDispatch()
        return stopped
    }

    override suspend fun restorePendingTasks(limit: Int) {
        // 启动恢复由 DownloadStartupRecovery 在调度/认领前统一执行（且只成功一次），
        // 这里不再独立修改 DOWNLOADING，只发一次启动唤醒。
        wakeDispatch()
    }

    override suspend fun resetStuckTasks(): Int {
        val now = System.currentTimeMillis()
        val staleBefore = now - STALE_TIMEOUT_MS

        // 超时无进度的 DOWNLOADING → PENDING，并按旧 token 取消对应 Work，
        // 避免按章节名误取消用户重置后启动的新一代 Work。
        val staleTasks = repository.resetStaleDownloadingTasks(staleBefore = staleBefore, now = now)
        staleTasks.forEach { stale ->
            runCatching { workController.cancelTaskWorkByToken(stale.taskId, stale.workerToken) }
                .onFailure { Log.w(TAG, "cancel stale work failed: taskId=${stale.taskId}", it) }
        }

        val waitingCount = repository.requeueWaitingForNetworkTasks(now = now)
        wakeDispatch()

        return staleTasks.size + waitingCount
    }

    override suspend fun resetFailedTasks(): Int {
        val count = repository.resetFailedTasks(now = System.currentTimeMillis())
        wakeDispatch()
        return count
    }

    override suspend fun onNetworkAvailable() {
        // 只表达“值得检查”，是否重排 WAITING_FOR_NETWORK 由调度 Worker 按实际网络条件判断
        wakeDispatch()
    }

    // ── 私有帮助函数 ────────────────────────────────────────────────────────

    /** 取消章节 Work 失败只记日志：状态已落库，Worker 的 token 校验会阻止它继续写结果。 */
    private suspend fun cancelTaskWorkSafely(taskId: String) {
        runCatching { workController.cancelTaskWork(taskId) }
            .onFailure { Log.w(TAG, "cancel task work failed: taskId=$taskId", it) }
    }

    /**
     * 提交一次即时调度（NOW）。
     *
     * 这些入口大多在“业务状态已落库”之后调用，入队失败不应把异常抛给 UI；
     * 失败时退回预约 60 秒后的 TICK，保证队列不会永久停摆。
     */
    private suspend fun wakeDispatch() {
        repeat(WAKE_ATTEMPTS) { attempt ->
            val nowError = runCatching { workController.requestDispatchNow() }.exceptionOrNull()
            if (nowError == null) return

            Log.w(TAG, "request dispatch now failed (attempt=${attempt + 1}), fallback to tick", nowError)
            val tickError = runCatching { workController.armDispatchTick() }.exceptionOrNull()
            if (tickError == null) return

            Log.e(TAG, "arm dispatch tick failed (attempt=${attempt + 1})", tickError)
            if (attempt < WAKE_ATTEMPTS - 1) delay(WAKE_RETRY_DELAY_MS)
        }
        Log.e(TAG, "wake dispatch failed after $WAKE_ATTEMPTS attempts")
    }

    /**
     * 将任务置为 PENDING 并触发一次调度分发。
     *
     * @param cancelExistingWork resume 场景传 true，先停掉旧 Work 再重新入队，
     *                           避免旧 Worker 在 backoff / waiting 期间占着 token。
     */
    private suspend fun markPendingAndDispatch(taskId: String, cancelExistingWork: Boolean) {
        val task = repository.getTask(taskId) ?: return
        if (task.status in terminalStatuses) return
        repository.markPending(taskId = taskId, nextScheduleAt = System.currentTimeMillis())
        if (cancelExistingWork) cancelTaskWorkSafely(taskId)
        wakeDispatch()
    }
}
