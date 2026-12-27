package com.shizq.bika.core.download.scheduler

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.shizq.bika.core.download.worker.ChapterDownloadWorker
import com.shizq.bika.core.download.worker.DelegatingWorker
import com.shizq.bika.core.download.worker.DownloadDispatchWorker
import com.shizq.bika.core.download.worker.DownloadWorkSpec
import com.shizq.bika.core.download.worker.delegatedData
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.TimeUnit

@Singleton
class WorkManagerDownloadWorkController @Inject constructor(
    @ApplicationContext context: Context,
) : DownloadWorkController {

    private val workManager = WorkManager.getInstance(context)

    override suspend fun enqueueTaskWork(taskId: String, replace: Boolean) {
        val inputData = Data.Builder()
            .putAll(ChapterDownloadWorker::class.delegatedData())
            .putString(DownloadWorkSpec.KEY_TASK_ID, taskId)
            .build()

        val request = OneTimeWorkRequestBuilder<DelegatingWorker>()
            .setInputData(inputData)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .addTag(DownloadWorkSpec.TAG_CHAPTER_DOWNLOAD)
            .addTag(DownloadWorkSpec.taskTag(taskId))
            .build()

        workManager.enqueueUniqueWork(
            DownloadWorkSpec.uniqueTaskWorkName(taskId),
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        ).await()
    }

    override suspend fun cancelTaskWork(taskId: String) {
        workManager.cancelUniqueWork(DownloadWorkSpec.uniqueTaskWorkName(taskId)).await()
    }

    override suspend fun cancelTaskWorkByToken(taskId: String, workerToken: String?) {
        val workId = workerToken?.let { token ->
            runCatching { UUID.fromString(token) }.getOrNull()
        }
        if (workId == null) {
            // 历史行没有有效 token：只标失败、释放数据库槽位，不猜新 Work 的身份
            Log.w(TAG, "cancelTaskWorkByToken: invalid token, skip cancel: taskId=$taskId")
            return
        }
        workManager.cancelWorkById(workId).await()
    }

    override suspend fun requestDispatchNow() {
        val inputData = Data.Builder()
            .putAll(DownloadDispatchWorker::class.delegatedData())
            .putString(DownloadWorkSpec.KEY_DISPATCH_MODE, DownloadWorkSpec.DISPATCH_MODE_NOW)
            .build()

        val request = OneTimeWorkRequestBuilder<DelegatingWorker>()
            .setInputData(inputData)
            .addTag(DownloadWorkSpec.TAG_DOWNLOAD_DISPATCH)
            .build()

        workManager.enqueueUniqueWork(
            DownloadWorkSpec.UNIQUE_DISPATCH_NOW_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        ).await()
    }

    override suspend fun armDispatchTick() {
        val inputData = Data.Builder()
            .putAll(DownloadDispatchWorker::class.delegatedData())
            .putString(DownloadWorkSpec.KEY_DISPATCH_MODE, DownloadWorkSpec.DISPATCH_MODE_TICK)
            .build()

        val request = OneTimeWorkRequestBuilder<DelegatingWorker>()
            .setInputData(inputData)
            .addTag(DownloadWorkSpec.TAG_DOWNLOAD_DISPATCH)
            .setInitialDelay(DownloadWorkSpec.TICK_DELAY_MS, TimeUnit.MILLISECONDS)
            .build()

        workManager.enqueueUniqueWork(
            DownloadWorkSpec.UNIQUE_DISPATCH_TICK_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        ).await()
    }

    override suspend fun cancelTaskAndAwaitStopped(
        taskId: String,
        timeoutMs: Long,
    ): Boolean {
        val uniqueName = DownloadWorkSpec.uniqueTaskWorkName(taskId)
        // 取消入队失败不直接报错：下面会等它真的停下来，超时则返回 false 交给上层提示
        runCatching { workManager.cancelUniqueWork(uniqueName).await() }
            .onFailure { Log.w(TAG, "cancelUniqueWork failed: taskId=$taskId", it) }

        // 用 WorkInfo Flow 响应式等待，避免固定间隔轮询的浪费和延迟。
        // getWorkInfosForUniqueWorkFlow 在没有匹配 Work 时发射空列表，
        // 空列表等同于已停止（没有活跃 Work），直接视为成功。
        return withTimeoutOrNull(timeoutMs) {
            workManager.getWorkInfosForUniqueWorkFlow(uniqueName)
                .first { infos ->
                    infos.none { info ->
                        info.state == WorkInfo.State.ENQUEUED ||
                                info.state == WorkInfo.State.RUNNING ||
                                info.state == WorkInfo.State.BLOCKED
                    }
                }
            true
        } ?: false
    }

    private companion object {
        private const val TAG = "DownloadWorkCtrl"
    }
}
