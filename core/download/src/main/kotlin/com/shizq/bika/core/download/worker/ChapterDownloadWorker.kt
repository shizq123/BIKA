package com.shizq.bika.core.download.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.shizq.bika.core.datastore.UserPreferencesDataSource
import com.shizq.bika.core.download.executor.ChapterDownloadExecutor
import com.shizq.bika.core.download.executor.ChapterDownloadResult
import com.shizq.bika.core.download.model.DownloadTask
import com.shizq.bika.core.download.notification.DownloadNotificationManager
import com.shizq.bika.core.download.recovery.DownloadStartupRecovery
import com.shizq.bika.core.download.repository.ClaimDownloadTaskResult
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import com.shizq.bika.core.download.scheduler.DownloadQueuePolicy
import com.shizq.bika.core.download.scheduler.DownloadWorkController
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@HiltWorker
class ChapterDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: DownloadTaskRepository,
    private val executor: ChapterDownloadExecutor,
    private val queuePolicy: DownloadQueuePolicy,
    private val workController: DownloadWorkController,
    private val notificationManager: DownloadNotificationManager,
    private val userPreferencesDataSource: UserPreferencesDataSource,
    private val startupRecovery: DownloadStartupRecovery,
) : CoroutineWorker(appContext, params) {

    /** 通知开关关闭时仅构造对象（DelegatingWorker 透传调用），不会真正贴通知。 */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        notificationManager.buildForegroundInfo()

    override suspend fun doWork(): Result {
        val taskId = inputData.getString(DownloadWorkSpec.KEY_TASK_ID)
            ?: return Result.failure()

        val workerToken = id.toString()
        Log.d(TAG, "doWork start: taskId=$taskId workerToken=$workerToken")

        // 先等启动恢复完成（只成功执行一次），避免把本进程刚认领的任务又清回 PENDING，
        // 也避免认领上一进程遗留的 DOWNLOADING（它们会被恢复成 PENDING）。
        try {
            startupRecovery.ensureRecovered()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "startup recovery failed, retry: taskId=$taskId", e)
            return Result.retry()
        }

        var claimed = false
        return try {
            when (
                val claimResult = repository.tryClaimTask(
                    taskId = taskId,
                    workerToken = workerToken,
                    maxConcurrent = queuePolicy.maxConcurrentChapters(),
                )
            ) {
                ClaimDownloadTaskResult.NotFound -> {
                    Log.w(TAG, "claim NotFound: taskId=$taskId")
                    Result.success()
                }

                ClaimDownloadTaskResult.NotRunnable -> {
                    Log.d(TAG, "claim NotRunnable: taskId=$taskId")
                    Result.success()
                }

                // NoSlot / NotFound / NotRunnable 不主动唤醒调度，
                // 由实际完成事件和看门狗兜底扫描接手，避免候选 Work 互相唤醒空转。
                ClaimDownloadTaskResult.NoSlot -> {
                    Log.d(TAG, "claim NoSlot: taskId=$taskId")
                    Result.success()
                }

                is ClaimDownloadTaskResult.Claimed -> {
                    claimed = true
                    Log.d(TAG, "claim success: taskId=$taskId, executing...")
                    handleClaimedTask(
                        task = claimResult.task,
                        workerToken = workerToken,
                    )
                }
            }
        } catch (e: CancellationException) {
            // WorkManager 停止 Worker（如 NetworkType.CONNECTED 约束失效、系统回收、超时）时，
            // 任务会停在 DOWNLOADING 直到 5 分钟看门狗才被标为 FAILED。
            // 这里在 NonCancellable 中把仍归本 Worker 持有的任务释放回 PENDING，
            // 让它在网络/条件满足后自动重新调度（用户取消/暂停/删除或已被看门狗
            // 标为 FAILED 时 token 不匹配，SQL 不会命中，不会被复活）。
            withContext(NonCancellable) {
                runCatching {
                    repository.releaseOwnedDownloadingTask(taskId, workerToken)
                }.onFailure { error ->
                    Log.w(TAG, "release task on cancel failed: taskId=$taskId", error)
                }
            }
            throw e
        } finally {
            // 只有真正认领过（结果写库或释放了认领）才提交即时调度：
            // 唤醒走独立的 NOW 队列（APPEND_OR_REPLACE），不会取消正在执行的调度，
            // 也不会被已排队的延迟唤醒顶掉。
            // 入队失败时退回预约 60 秒后的 TICK，至少不会让队列永久停摆。
            if (claimed) {
                withContext(NonCancellable) {
                    runCatching { workController.requestDispatchNow() }
                        .onFailure { error ->
                            Log.w(TAG, "request dispatch now failed: taskId=$taskId", error)
                            runCatching { workController.armDispatchTick() }
                                .onFailure { tickError ->
                                    Log.e(
                                        TAG,
                                        "arm dispatch tick failed: taskId=$taskId",
                                        tickError,
                                    )
                                }
                        }
                }
            }
        }
    }

    /** 把当前 Worker 提升为前台（带通知），失败降级为普通下载，不影响任务结果。 */
    private suspend fun promoteToForeground(taskId: String) {
        try {
            setForeground(notificationManager.buildForegroundInfo())
            notificationManager.startTicker()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Android 12+ 后台启动前台服务受限（ForegroundServiceStartNotAllowedException）等
            Log.w(TAG, "setForeground failed, fallback to normal download: taskId=$taskId", e)
        }
    }

    private suspend fun handleClaimedTask(
        task: DownloadTask,
        workerToken: String,
    ): Result {
        val showNotification = runCatching {
            userPreferencesDataSource.userData.first().download.showDownloadNotification
        }.getOrDefault(false)

        var foregroundPromoted = showNotification
        if (showNotification) {
            promoteToForeground(task.id)
        }

        // 进度回调始终传入：下载中途用户打开通知开关时，下一次进度上报就把当前章节
        // 提升为前台保活（否则要等下一章才生效）。
        val onProgress: suspend (Int, Int) -> Unit = { _, _ ->
            if (!foregroundPromoted && notificationManager.isEnabled) {
                foregroundPromoted = true
                promoteToForeground(task.id)
            }
            notificationManager.onProgress()
        }

        return when (val result = executor.execute(task, workerToken, onProgress)) {
            is ChapterDownloadResult.Success -> {
                Log.d(TAG, "download success: taskId=${task.id} pages=${result.totalPages}")
                repository.markCompletedOwned(
                    taskId = task.id,
                    workerToken = workerToken,
                    localPath = result.localPath,
                    totalPages = result.totalPages,
                )
                Result.success()
            }

            is ChapterDownloadResult.WaitingForNetwork -> {
                Log.d(TAG, "waiting for network: taskId=${task.id} code=${result.errorCode}")
                repository.markWaitingForNetworkOwned(
                    taskId = task.id,
                    workerToken = workerToken,
                    errorCode = result.errorCode,
                    message = result.message,
                )
                Result.success()
            }

            is ChapterDownloadResult.Failed -> {
                if (result.recoverable) {
                    val nextDelay = queuePolicy.nextRetryDelayMs(task.retryCount + 1)
                    val nextScheduleAt = System.currentTimeMillis() + nextDelay
                    Log.w(
                        TAG,
                        "download failed (recoverable), retry in ${nextDelay}ms: taskId=${task.id} code=${result.errorCode}"
                    )
                    repository.requeueRecoverableOwned(
                        taskId = task.id,
                        workerToken = workerToken,
                        nextScheduleAt = nextScheduleAt,
                        errorCode = result.errorCode,
                        message = result.message,
                    )
                } else {
                    Log.e(
                        TAG,
                        "download failed (fatal): taskId=${task.id} code=${result.errorCode} msg=${result.message}"
                    )
                    repository.markFailedOwned(
                        taskId = task.id,
                        workerToken = workerToken,
                        errorCode = result.errorCode,
                        message = result.message,
                        incrementRetryCount = false,
                    )
                }

                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "ChapterDownloadWorker"
    }
}