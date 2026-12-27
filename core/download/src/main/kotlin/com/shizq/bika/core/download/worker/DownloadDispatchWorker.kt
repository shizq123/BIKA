package com.shizq.bika.core.download.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.shizq.bika.core.datastore.UserPreferencesDataSource
import com.shizq.bika.core.download.monitor.NetworkMonitor
import com.shizq.bika.core.download.recovery.DownloadStartupRecovery
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import com.shizq.bika.core.download.scheduler.DownloadQueuePolicy
import com.shizq.bika.core.download.scheduler.DownloadWorkController
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlin.math.max

@HiltWorker
class DownloadDispatchWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: DownloadTaskRepository,
    private val workController: DownloadWorkController,
    private val queuePolicy: DownloadQueuePolicy,
    private val networkMonitor: NetworkMonitor,
    private val userPreferencesDataSource: UserPreferencesDataSource,
    private val startupRecovery: DownloadStartupRecovery,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result =
        when (val mode = inputData.getString(DownloadWorkSpec.KEY_DISPATCH_MODE)) {
            DownloadWorkSpec.DISPATCH_MODE_TICK -> {
                // 延迟唤醒只负责发一个 NOW，不认领章节、不改 Room、不自行续约
                Log.d(TAG, "tick: request dispatch now")
                enqueueNowOrRetry(context = "tick")
            }

            DownloadWorkSpec.DISPATCH_MODE_NOW -> runDispatchNow()

            else -> {
                // 升级前遗留的 download_dispatch（没有模式标记）：只转发一次 NOW 后结束，
                // 不再续约旧链。
                Log.d(TAG, "legacy dispatch work (mode=$mode): forward to NOW once")
                enqueueNowOrRetry(context = "legacy")
            }
        }

    /** 等待 NOW 入队被 WorkManager 接受，失败则让当前 Work 重试。 */
    private suspend fun enqueueNowOrRetry(context: String): Result =
        try {
            workController.requestDispatchNow()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "$context: enqueue NOW failed, retry", e)
            Result.retry()
        }

    private suspend fun runDispatchNow(): Result {
        // 1. 先恢复：把上一进程遗留的 DOWNLOADING 重置回 PENDING（本进程只成功执行一次）
        try {
            startupRecovery.ensureRecovered()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "startup recovery failed, retry dispatch later", e)
            return Result.retry()
        }

        // 2~5 步全部是幂等操作（看门狗/重排/投递 KEEP/预约 TICK），
        // 任何临时失败（读库、读偏好、入队失败）都让本次调度重试，避免调度链断掉。
        return try {
            val now = System.currentTimeMillis()

            // 超时看门狗：长时间无进度更新的 DOWNLOADING 踢到 FAILED，释放并发槽位
            runWatchdog(now)

            // 网络等待重排：网络条件满足时把 WAITING_FOR_NETWORK 拉回 PENDING
            requeueWaitingForNetworkIfPossible(now)

            // 按优先级与 next_schedule_at 投递章节 Work
            dispatchCandidates(now)

            // 用一条查询判断还有没有活跃任务，有则预约约 60 秒后的 TICK
            val hasSchedulableTasks = repository.hasSchedulableTasks()
            if (hasSchedulableTasks) {
                workController.armDispatchTick()
            }
            Log.d(TAG, "dispatch done: hasSchedulableTasks=$hasSchedulableTasks")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "dispatch failed, retry", e)
            Result.retry()
        }
    }

    private suspend fun runWatchdog(now: Long) {
        val staleBefore = now - DownloadWorkSpec.STALE_TIMEOUT_MS
        val timedOut = repository.markStaleDownloadingTasksFailed(
            staleBefore = staleBefore,
            now = now,
        )
        timedOut.forEach { task ->
            Log.w(TAG, "watchdog: task timeout, mark FAILED: taskId=${task.taskId}")
            // 按认领时的 token（WorkRequest UUID）取消具体旧 Work，
            // 避免按章节名误取消用户重置后启动的新一代 Work。
            // 取消失败只记日志：任务已落库 FAILED，Worker 的 token/状态校验会阻止它继续写结果。
            runCatching { workController.cancelTaskWorkByToken(task.taskId, task.workerToken) }
                .onFailure { error ->
                    Log.w(TAG, "watchdog: cancel stale work failed: taskId=${task.taskId}", error)
                }
        }
    }

    private suspend fun requeueWaitingForNetworkIfPossible(now: Long) {
        if (repository.countWaitingForNetworkTasks() == 0) return

        val overWifiOnly = userPreferencesDataSource.userData.first().download.overWifiOnly
        val networkOk = if (overWifiOnly) {
            networkMonitor.isWifiConnected()
        } else {
            networkMonitor.isConnected()
        }
        if (!networkOk) return

        val requeued = repository.requeueWaitingForNetworkTasks(now = now)
        Log.d(TAG, "requeued waiting for network tasks: count=$requeued")
    }

    private suspend fun dispatchCandidates(now: Long) {
        val maxConcurrent = queuePolicy.maxConcurrentChapters()
        val running = repository.countRunningTasks()
        val freeSlots = max(0, maxConcurrent - running)
        Log.d(
            TAG,
            "dispatch start: running=$running maxConcurrent=$maxConcurrent freeSlots=$freeSlots"
        )

        if (freeSlots <= 0) return

        // 故意多拿一点候选，避免部分候选已经有 active work 导致空槽闲置
        val candidates = repository.getDispatchableTasks(
            now = now,
            limit = freeSlots * 3,
        )
        Log.d(TAG, "dispatchable candidates: count=${candidates.size}")

        candidates.forEach { task ->
            Log.d(TAG, "enqueue task work: taskId=${task.id}")
            workController.enqueueTaskWork(
                taskId = task.id,
                replace = false,
            )
        }
    }

    companion object {
        private const val TAG = "DownloadDispatch"
    }
}
