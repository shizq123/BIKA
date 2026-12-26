package com.shizq.bika.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.shizq.bika.core.model.download.DownloadErrorCode
import com.shizq.bika.core.model.download.DownloadStatus
import com.shizq.bika.core.database.model.DownloadTaskEntity
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

@Dao
interface DownloadTaskDao {

    @Upsert
    suspend fun upsert(task: DownloadTaskEntity)

    @Upsert
    suspend fun upsert(tasks: List<DownloadTaskEntity>)

    @Delete
    suspend fun delete(task: DownloadTaskEntity)

    @Delete
    suspend fun delete(tasks: List<DownloadTaskEntity>)

    @Query("DELETE FROM downloadTask WHERE id = :taskId")
    suspend fun deleteById(taskId: String)

    @Query("SELECT * FROM downloadTask ORDER BY priority DESC, createdAt DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM downloadTask WHERE comicId = :comicId ORDER BY episodeOrder ASC")
    fun observeByComic(comicId: String): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM downloadTask WHERE id = :taskId LIMIT 1")
    fun observeById(taskId: String): Flow<DownloadTaskEntity?>

    @Query("SELECT * FROM downloadTask WHERE id = :taskId LIMIT 1")
    suspend fun getById(taskId: String): DownloadTaskEntity?

    @Query(
        """
        SELECT * FROM downloadTask
        WHERE status IN (:statusNames)
        ORDER BY priority DESC, createdAt ASC
        LIMIT :limit
        """
    )
    suspend fun getByStatuses(
        statusNames: List<String>,
        limit: Int,
    ): List<DownloadTaskEntity>

    @Query(
        """
        UPDATE downloadTask
        SET downloadedPages = :downloadedPages,
            totalPages = :totalPages,
            progress = :progress,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun updateProgress(
        taskId: String,
        downloadedPages: Int,
        totalPages: Int,
        progress: Int,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET status = :status,
            errorCode = :errorCode,
            errorMessage = :errorMessage,
            retryCount = retryCount + :retryDelta,
            completedAt = :completedAt,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun updateStatus(
        taskId: String,
        status: DownloadStatus,
        errorCode: DownloadErrorCode,
        errorMessage: String,
        retryDelta: Int,
        completedAt: Instant?,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET status = :status,
            errorCode = :errorCode,
            errorMessage = :errorMessage,
            localPath = :localPath,
            progress = 100,
            totalPages = :totalPages,
            downloadedPages = :downloadedPages,
            completedAt = :completedAt,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun markCompleted(
        taskId: String,
        status: DownloadStatus,
        errorCode: DownloadErrorCode,
        errorMessage: String,
        localPath: String,
        totalPages: Int,
        downloadedPages: Int,
        completedAt: Instant,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET localPath = :localPath,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun updateLocalPath(
        taskId: String,
        localPath: String,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET isViewed = 1,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun markAsViewed(
        taskId: String,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET priority = :priority,
            updatedAt = :updatedAt
        WHERE id = :taskId
        """
    )
    suspend fun updatePriority(
        taskId: String,
        priority: Int,
        updatedAt: Instant,
    )

    @Query(
        """
        UPDATE downloadTask
        SET status = :targetStatus,
            errorCode = :errorCode,
            errorMessage = :errorMessage,
            updatedAt = :updatedAt
        WHERE status = :sourceStatus
        """
    )
    suspend fun replaceStatus(
        sourceStatus: DownloadStatus,
        targetStatus: DownloadStatus,
        errorCode: DownloadErrorCode,
        errorMessage: String,
        updatedAt: Instant,
    ): Int

    @Transaction
    suspend fun bringToTop(taskId: String, updatedAt: Instant) {
        val nextPriority = getMaxPriority() + 1
        updatePriority(taskId, nextPriority, updatedAt)
    }

    @Query(
        """
    SELECT * FROM downloadTask
    WHERE status = :status
      AND next_schedule_at <= :now
    ORDER BY priority DESC, createdAt ASC, id ASC
    LIMIT :limit
"""
    )
    suspend fun getDispatchableTasks(
        status: DownloadStatus = DownloadStatus.PENDING,
        now: Long,
        limit: Int,
    ): List<DownloadTaskEntity>

    @Query(
        """
    SELECT MIN(next_schedule_at)
    FROM downloadTask
    WHERE status = :status
      AND next_schedule_at > :now
"""
    )
    suspend fun getNextPendingScheduleAt(
        status: DownloadStatus = DownloadStatus.PENDING,
        now: Long,
    ): Long?

    @Query(
        """
    SELECT COUNT(*)
    FROM downloadTask
    WHERE status = :status
"""
    )
    suspend fun countTasksByStatus(
        status: DownloadStatus,
    ): Int

    /**
     * 是否还有活跃任务（PENDING / DOWNLOADING / WAITING_FOR_NETWORK）。
     *
     * 单条 EXISTS 查询，避免分多次读取时任务在读取间发生状态迁移而漏计数
     * （例如最后一个 PENDING 在两次计数之间被认领成 DOWNLOADING）。
     * 不按 `next_schedule_at` 过滤：远期退避任务也维持低频轮询。
     */
    @Query(
        """
    SELECT EXISTS(
        SELECT 1 FROM downloadTask
        WHERE status IN (:statuses)
    )
"""
    )
    suspend fun hasTasksWithStatuses(statuses: List<String>): Boolean

    @Query(
        """
    UPDATE downloadTask
    SET status = :downloadingStatus,
        worker_token = :workerToken,
        updatedAt = :now,
        errorCode = 'NONE',
        errorMessage = ''
    WHERE id = :taskId
      AND status = :pendingStatus
      AND next_schedule_at <= :now
      AND (SELECT COUNT(*) FROM downloadTask WHERE status = :downloadingStatus) < :maxConcurrent
"""
    )
    suspend fun claimPendingTask(
        taskId: String,
        workerToken: String,
        now: Long,
        maxConcurrent: Int,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET downloadedPages = :downloadedPages,
        totalPages = :totalPages,
        progress = CASE WHEN :totalPages > 0
                        THEN CAST((:downloadedPages * 100 / :totalPages) AS INTEGER)
                        ELSE 0 END,
        updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun updateProgressOwned(
        taskId: String,
        workerToken: String,
        downloadedPages: Int,
        totalPages: Int,
        now: Long,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :completedStatus,
        worker_token = NULL,
        localPath = :localPath,
        downloadedPages = :totalPages,
        totalPages = :totalPages,
        progress = 100,
        errorCode = 'NONE',
        errorMessage = '',
        updatedAt = :now,
        completedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun markCompletedOwned(
        taskId: String,
        workerToken: String,
        localPath: String,
        totalPages: Int,
        now: Long,
        completedStatus: DownloadStatus = DownloadStatus.COMPLETED,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :waitingStatus,
        worker_token = NULL,
        errorCode = :errorCode,
        errorMessage = :message,
        updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun markWaitingForNetworkOwned(
        taskId: String,
        workerToken: String,
        errorCode: String?,
        message: String?,
        now: Long,
        waitingStatus: DownloadStatus = DownloadStatus.WAITING_FOR_NETWORK,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        retryCount = retryCount + 1,
        next_schedule_at = :nextScheduleAt,
        errorCode = :errorCode,
        errorMessage = :message,
        updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun requeueRecoverableOwned(
        taskId: String,
        workerToken: String,
        nextScheduleAt: Long,
        errorCode: String?,
        message: String?,
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :failedStatus,
        worker_token = NULL,
        retryCount = CASE WHEN :incrementRetryCount THEN retryCount + 1 ELSE retryCount END,
        errorCode = :errorCode,
        errorMessage = :message,
        updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun markFailedOwned(
        taskId: String,
        workerToken: String,
        errorCode: String?,
        message: String?,
        incrementRetryCount: Boolean,
        now: Long,
        failedStatus: DownloadStatus = DownloadStatus.FAILED,
    ): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        next_schedule_at = :now,
        updatedAt = :now,
        errorCode = 'NONE',
        errorMessage = ''
    WHERE status = :waitingStatus
"""
    )
    suspend fun requeueWaitingForNetworkTasks(
        now: Long,
        waitingStatus: DownloadStatus = DownloadStatus.WAITING_FOR_NETWORK,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
    ): Int

    /**
     * 把 `updatedAt < staleBefore` 的 DOWNLOADING 任务置为 FAILED（看门狗超时）。
     * 不递增 retryCount（不自动重试，由用户手动重置）。
     */
    @Query(
        """
    UPDATE downloadTask
    SET status = :failedStatus,
        worker_token = NULL,
        errorCode = :errorCode,
        errorMessage = :errorMessage,
        updatedAt = :now
    WHERE status = :downloadingStatus
      AND updatedAt < :staleBefore
"""
    )
    suspend fun markStaleDownloadingFailed(
        staleBefore: Long,
        now: Long,
        errorCode: String = "TIMEOUT",
        errorMessage: String = "下载超时（超过 5 分钟无进度更新）",
        failedStatus: DownloadStatus = DownloadStatus.FAILED,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): Int

    /** 查询超时无进度的 DOWNLOADING 任务（带当前 worker_token，供上层按 token 取消具体 Work）。 */
    @Query(
        """
    SELECT id, worker_token FROM downloadTask
    WHERE status = :downloadingStatus
      AND updatedAt < :staleBefore
"""
    )
    suspend fun getStaleDownloadingTasks(
        staleBefore: Long,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): List<StaleDownloadingTask>

    /**
     * 看门狗事务：把超时的 DOWNLOADING 任务置为 FAILED，返回被标记的任务（含旧 token）。
     */
    @Transaction
    suspend fun markStaleDownloadingTasksFailed(
        staleBefore: Long,
        now: Long,
    ): List<StaleDownloadingTask> {
        val stale = getStaleDownloadingTasks(staleBefore)
        if (stale.isEmpty()) return emptyList()
        markStaleDownloadingFailed(staleBefore = staleBefore, now = now)
        return stale
    }

    /**
     * 把超时的 DOWNLOADING 任务重置回 PENDING（清 token、重置调度时间与错误信息）。
     */
    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        next_schedule_at = :now,
        errorCode = 'NONE',
        errorMessage = '',
        updatedAt = :now
    WHERE status = :downloadingStatus
      AND updatedAt < :staleBefore
"""
    )
    suspend fun resetStaleDownloadingToPendingInternal(
        staleBefore: Long,
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): Int

    /** 重置超时 DOWNLOADING 任务的事务，返回被重置的任务（含旧 token）。 */
    @Transaction
    suspend fun resetStaleDownloadingToPending(
        staleBefore: Long,
        now: Long,
    ): List<StaleDownloadingTask> {
        val stale = getStaleDownloadingTasks(staleBefore)
        if (stale.isEmpty()) return emptyList()
        resetStaleDownloadingToPendingInternal(staleBefore = staleBefore, now = now)
        return stale
    }

    /** 把全部 FAILED 任务重置回 PENDING（清错误信息与重试计数）。 */
    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        next_schedule_at = :now,
        errorCode = 'NONE',
        errorMessage = '',
        retryCount = 0,
        updatedAt = :now
    WHERE status = :failedStatus
"""
    )
    suspend fun resetFailedToPending(
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
        failedStatus: DownloadStatus = DownloadStatus.FAILED,
    ): Int

    /**
     * 启动恢复专用：把全部 DOWNLOADING 任务重置回 PENDING。
     * 与 [replaceStatus] 不同，这里会同时清空 `worker_token` 并重置 `next_schedule_at`，
     * 否则残留的 token 会让旧 Worker 认领失败、槽位又一直被占用。
     */
    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        next_schedule_at = :now,
        errorCode = 'NONE',
        errorMessage = '',
        updatedAt = :now
    WHERE status = :downloadingStatus
"""
    )
    suspend fun resetInterruptedDownloadingTasks(
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): Int

    /**
     * Worker 被停止/取消（约束不满足、系统回收、看门狗取消等）时，把自己持有的
     * DOWNLOADING 任务释放回 PENDING，避免任务卡在 DOWNLOADING 直到 5 分钟看门狗超时。
     *
     * 仅当任务仍为 DOWNLOADING 且 `worker_token` 匹配时生效：
     * 用户取消/暂停/删除、或已被看门狗标记 FAILED 时都不会被复活。
     */
    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        next_schedule_at = :now,
        errorCode = 'NONE',
        errorMessage = '',
        updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
      AND status = :downloadingStatus
"""
    )
    suspend fun releaseOwnedDownloadingTask(
        taskId: String,
        workerToken: String,
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
        downloadingStatus: DownloadStatus = DownloadStatus.DOWNLOADING,
    ): Int

    /**
     * 轻量心跳：仅刷新 updatedAt，供长时间无进度更新的阶段（如拉取页列表）
     * 避免被 5 分钟看门狗误判为卡死。
     */
    @Query(
        """
    UPDATE downloadTask
    SET updatedAt = :now
    WHERE id = :taskId
      AND worker_token = :workerToken
"""
    )
    suspend fun touchTaskOwned(
        taskId: String,
        workerToken: String,
        now: Long,
    ): Int

    @Query(
        """
    SELECT COALESCE(MAX(priority), 0)
    FROM downloadTask
"""
    )
    suspend fun getMaxPriority(): Int

    @Query(
        """
    UPDATE downloadTask
    SET status = :pendingStatus,
        worker_token = NULL,
        next_schedule_at = :nextScheduleAt,
        updatedAt = :now,
        errorCode = 'NONE',
        errorMessage = ''
    WHERE id = :taskId
"""
    )
    suspend fun markPending(
        taskId: String,
        nextScheduleAt: Long,
        now: Long,
        pendingStatus: DownloadStatus = DownloadStatus.PENDING,
    ): Int

    /**
     * 在单个事务内原子地认领一个待下载任务。
     *
     * 所有校验（任务存在、处于 PENDING、已到调度时间、并发槽位未满）均在一条 UPDATE SQL
     * 的 WHERE 子句中完成，避免分步读写之间的 TOCTOU 竞态。
     * UPDATE 影响行数为 1 表示认领成功，为 0 表示某项条件不满足。
     * 为了区分 NotFound / NoSlot / NotRunnable，在 UPDATE 之后做一次轻量只读查询。
     */
    @Transaction
    suspend fun claimPendingTaskTransactionally(
        taskId: String,
        workerToken: String,
        maxConcurrent: Int,
        now: Long,
    ): ClaimTaskOutcome {
        // 单条 UPDATE 原子完成：status 检查 + 时间检查 + 槽位检查 + 写 token
        val updated = claimPendingTask(
            taskId = taskId,
            workerToken = workerToken,
            now = now,
            maxConcurrent = maxConcurrent,
        )

        if (updated == 1) {
            val claimed = getById(taskId) ?: return ClaimTaskOutcome.NotFound
            return ClaimTaskOutcome.Claimed(claimed)
        }

        // UPDATE 未命中：做一次只读查询区分失败原因，便于调用方决策
        val entity = getById(taskId) ?: return ClaimTaskOutcome.NotFound

        if (entity.status != DownloadStatus.PENDING || entity.nextScheduleAt > now) {
            return ClaimTaskOutcome.NotRunnable
        }

        // status/时间条件满足却未更新，说明并发槽位已满
        return ClaimTaskOutcome.NoSlot
    }
}

/** [DownloadTaskDao.getStaleDownloadingTasks] 的查询结果：任务 ID + 认领时的 worker_token。 */
data class StaleDownloadingTask(
    val id: String,
    @ColumnInfo(name = "worker_token")
    val workerToken: String?,
)

/** [DownloadTaskDao.claimPendingTaskTransactionally] 的认领结果。 */
sealed interface ClaimTaskOutcome {
    data class Claimed(val task: DownloadTaskEntity) : ClaimTaskOutcome
    data object NoSlot : ClaimTaskOutcome
    data object NotRunnable : ClaimTaskOutcome
    data object NotFound : ClaimTaskOutcome
}