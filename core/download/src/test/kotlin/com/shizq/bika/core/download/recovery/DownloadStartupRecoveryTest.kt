package com.shizq.bika.core.download.recovery

import com.shizq.bika.core.download.model.DownloadTask
import com.shizq.bika.core.download.repository.ClaimDownloadTaskResult
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import com.shizq.bika.core.download.repository.StaleDownloadingTask
import com.shizq.bika.core.model.download.DownloadErrorCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * [DownloadStartupRecovery] 的并发与失败重试语义：
 * - 并发调用只成功执行一次恢复；
 * - 恢复失败不记为完成，后续调用可再次尝试。
 */
class DownloadStartupRecoveryTest {

    @Test
    fun `并发调用只执行一次恢复`() = runTest {
        val repository = FakeDownloadTaskRepository()
        val recovery = DownloadStartupRecovery(repository)

        coroutineScope {
            (1..16).map { async { recovery.ensureRecovered() } }.awaitAll()
        }

        assertEquals(1, repository.resetCalls)
    }

    @Test
    fun `已恢复后再次调用不再重置`() = runTest {
        val repository = FakeDownloadTaskRepository()
        val recovery = DownloadStartupRecovery(repository)

        recovery.ensureRecovered()
        recovery.ensureRecovered()

        assertEquals(1, repository.resetCalls)
    }

    @Test
    fun `首次失败不记为完成并允许重试`() = runTest {
        val repository = FakeDownloadTaskRepository(failuresBeforeSuccess = 1)
        val recovery = DownloadStartupRecovery(repository)

        assertFailsWith<IllegalStateException> { recovery.ensureRecovered() }
        assertEquals(0, repository.successfulResets)

        // 第二次尝试成功，且后续调用不再重复
        recovery.ensureRecovered()
        recovery.ensureRecovered()
        assertEquals(1, repository.successfulResets)
        assertEquals(2, repository.resetCalls)
    }

    @Test
    fun `恢复失败时等待中的并发调用不会误判为已完成`() = runTest {
        val repository = FakeDownloadTaskRepository(failuresBeforeSuccess = 1)
        val recovery = DownloadStartupRecovery(repository)
        val entered = CompletableDeferred<Unit>()
        repository.onResetStart = { entered.complete(Unit) }

        val first = async { runCatching { recovery.ensureRecovered() } }
        entered.await()
        // 首个调用失败后，第二次调用会重新执行恢复并成功
        first.await()
        recovery.ensureRecovered()

        assertTrue(repository.successfulResets >= 1)
        assertEquals(1, repository.successfulResets)
    }

    private class FakeDownloadTaskRepository(
        private val failuresBeforeSuccess: Int = 0,
    ) : DownloadTaskRepository {

        var resetCalls: Int = 0
            private set
        var successfulResets: Int = 0
            private set
        var onResetStart: (() -> Unit)? = null

        override suspend fun resetInterruptedTasks(): Int {
            resetCalls++
            onResetStart?.invoke()
            if (resetCalls <= failuresBeforeSuccess) {
                throw IllegalStateException("模拟恢复失败")
            }
            successfulResets++
            return 1
        }

        override fun observeAllTasks(): Flow<List<DownloadTask>> = emptyFlow()
        override fun observeTasksByComic(comicId: String): Flow<List<DownloadTask>> = emptyFlow()
        override fun observeTask(taskId: String): Flow<DownloadTask?> = emptyFlow()
        override suspend fun getTask(taskId: String): DownloadTask? = TODO()
        override suspend fun getSchedulableTasks(limit: Int): List<DownloadTask> = TODO()
        override suspend fun saveTask(task: DownloadTask) = TODO()
        override suspend fun saveTasks(tasks: List<DownloadTask>) = TODO()
        override suspend fun markPending(taskId: String, nextScheduleAt: Long) = TODO()
        override suspend fun markWaitingForNetwork(
            taskId: String,
            errorCode: DownloadErrorCode,
            message: String,
        ) = TODO()

        override suspend fun markDownloading(taskId: String) = TODO()
        override suspend fun markPaused(taskId: String) = TODO()
        override suspend fun markCanceled(taskId: String, message: String) = TODO()
        override suspend fun markFailed(
            taskId: String,
            errorCode: DownloadErrorCode,
            message: String,
            incrementRetryCount: Boolean,
        ) = TODO()

        override suspend fun markCompleted(taskId: String, localPath: String, totalPages: Int) = TODO()
        override suspend fun updateProgress(taskId: String, downloadedPages: Int, totalPages: Int) = TODO()
        override suspend fun updateLocalPath(taskId: String, localPath: String) = TODO()
        override suspend fun markAsViewed(taskId: String) = TODO()
        override suspend fun bringToTop(taskId: String) = TODO()
        override suspend fun updatePriority(taskId: String, priority: Int) = TODO()
        override suspend fun deleteTask(taskId: String) = TODO()
        override suspend fun countRunningTasks(): Int = TODO()
        override suspend fun countWaitingForNetworkTasks(): Int = TODO()
        override suspend fun hasSchedulableTasks(): Boolean = TODO()
        override suspend fun markStaleDownloadingTasksFailed(
            staleBefore: Long,
            now: Long,
        ): List<StaleDownloadingTask> = TODO()

        override suspend fun resetStaleDownloadingTasks(
            staleBefore: Long,
            now: Long,
        ): List<StaleDownloadingTask> = TODO()

        override suspend fun resetFailedTasks(now: Long): Int = TODO()
        override suspend fun getDispatchableTasks(now: Long, limit: Int): List<DownloadTask> = TODO()
        override suspend fun getNextPendingScheduleAt(now: Long): Long? = TODO()
        override suspend fun tryClaimTask(
            taskId: String,
            workerToken: String,
            maxConcurrent: Int,
        ): ClaimDownloadTaskResult = TODO()

        override suspend fun updateProgressOwned(
            taskId: String,
            workerToken: String,
            downloadedPages: Int,
            totalPages: Int,
        ) = TODO()

        override suspend fun touchTaskOwned(taskId: String, workerToken: String) = TODO()
        override suspend fun releaseOwnedDownloadingTask(taskId: String, workerToken: String) = TODO()
        override suspend fun markCompletedOwned(
            taskId: String,
            workerToken: String,
            localPath: String,
            totalPages: Int,
        ): Boolean = TODO()

        override suspend fun markWaitingForNetworkOwned(
            taskId: String,
            workerToken: String,
            errorCode: DownloadErrorCode,
            message: String,
        ): Boolean = TODO()

        override suspend fun requeueRecoverableOwned(
            taskId: String,
            workerToken: String,
            nextScheduleAt: Long,
            errorCode: DownloadErrorCode,
            message: String,
        ): Boolean = TODO()

        override suspend fun markFailedOwned(
            taskId: String,
            workerToken: String,
            errorCode: DownloadErrorCode,
            message: String,
            incrementRetryCount: Boolean,
        ): Boolean = TODO()

        override suspend fun requeueWaitingForNetworkTasks(now: Long): Int = TODO()
    }
}
