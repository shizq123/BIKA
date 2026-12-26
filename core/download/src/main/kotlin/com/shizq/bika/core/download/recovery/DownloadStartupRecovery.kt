package com.shizq.bika.core.download.recovery

import com.shizq.bika.core.download.repository.DownloadTaskRepository
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 进程级启动恢复入口。
 *
 * 冷启动时把上一进程遗留的 `DOWNLOADING` 任务重置回 `PENDING`（清 token、
 * 重置 `next_schedule_at`）。调度 Worker 与章节 Worker 都必须在“做正事”之前
 * 先 await [ensureRecovered]，保证：
 *
 * - 恢复只成功执行一次，不会把本进程刚认领的任务又清回 PENDING；
 * - 上一进程遗留的 Work 即使抢在 App 启动请求之前运行，也先恢复再认领；
 * - 恢复失败/被取消不记为完成，后续调用可再次尝试。
 */
@Singleton
class DownloadStartupRecovery @Inject constructor(
    private val repository: DownloadTaskRepository,
) {
    private val mutex = Mutex()

    @Volatile
    private var recovered = false

    /**
     * 确保本进程已执行过一次启动恢复。
     *
     * @throws Throwable 数据库操作失败时向上抛出，调用方不得继续认领/超时检查。
     */
    suspend fun ensureRecovered() {
        if (recovered) return
        mutex.withLock {
            if (recovered) return
            repository.resetInterruptedTasks()
            recovered = true
        }
    }
}
