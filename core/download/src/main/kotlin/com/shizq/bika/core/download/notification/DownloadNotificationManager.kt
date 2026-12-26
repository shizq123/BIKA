package com.shizq.bika.core.download.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.shizq.bika.core.coroutine.ApplicationScope
import com.shizq.bika.core.datastore.UserPreferencesDataSource
import com.shizq.bika.core.download.model.DownloadSpeedTracker
import com.shizq.bika.core.download.model.DownloadTask
import com.shizq.bika.core.download.model.formatDownloadSpeed
import com.shizq.bika.core.download.model.totalSpeedPagesPerSec
import com.shizq.bika.core.download.repository.DownloadTaskRepository
import com.shizq.bika.core.model.download.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 下载常驻通知管理器。
 *
 * 设计要点：
 * - **全局唯一**：所有任务共用 [DOWNLOAD_NOTIFICATION_ID] 一条通知，避免按章节刷屏。
 * - **单一内容源**：通知内容与速度统一由本管理器基于 `observeAllTasks()` 快照生成，
 *   避免并发 Worker 各贴不同内容导致闪烁。
 * - **开关控制**：偏好 `download.showDownloadNotification` 默认关闭；关闭时不发通知、
 *   不启动刷新循环（Worker 也不会调用 `setForeground`）。
 */
@Singleton
class DownloadNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: DownloadTaskRepository,
    private val userPreferencesDataSource: UserPreferencesDataSource,
    @ApplicationScope private val scope: CoroutineScope,
) {

    companion object {
        const val CHANNEL_ID = "download_progress"
        const val DOWNLOAD_NOTIFICATION_ID = 10001

        private const val TAG = "DownloadNotify"
        private const val CHANNEL_NAME = "下载进度"
        private const val TICK_INTERVAL_MS = 1_000L
        private const val MAX_RETRY_DELAY_MS = 30_000L
        private const val PREFERENCE_RETRY_DELAY_MS = 5_000L
    }

    private val speedTracker = DownloadSpeedTracker()

    private var tickerJob: Job? = null

    /**
     * 通知开关的内存缓存（由 [startObservingPreference] 持续更新）。
     * 章节 Worker 用它判断“下载中途用户打开了通知开关”，以便把当前章节提升为前台保活。
     */
    @Volatile
    private var preferenceEnabled: Boolean = false

    /** 当前通知开关是否开启（缓存值，读不到时为 false）。 */
    val isEnabled: Boolean
        get() = preferenceEnabled

    /**
     * 在 App 启动时调用一次：监听开关变化，开启时立刻启动刷新循环，
     * 关闭时停止刷新并撤掉已贴出的通知。
     */
    fun startObservingPreference() {
        scope.launch {
            while (currentCoroutineContext().isActive) {
                try {
                    userPreferencesDataSource.userData
                        .map { it.download.showDownloadNotification }
                        .distinctUntilChanged()
                        .collect { enabled ->
                            preferenceEnabled = enabled
                            if (enabled) {
                                startTicker()
                            } else {
                                stopTickerAndCancel()
                            }
                        }
                    // flow 正常结束（不会发生），退出循环
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // 通知是可选功能：偏好读取失败只记日志并稍后重试，
                    // 不能把异常抛到全局未捕获异常处理把 App 带崩。
                    Log.w(TAG, "监听下载通知开关失败，稍后重试", e)
                    stopTickerAndCancel()
                    delay(PREFERENCE_RETRY_DELAY_MS)
                }
            }
        }
    }

    private fun stopTickerAndCancel() {
        preferenceEnabled = false
        tickerJob?.cancel()
        tickerJob = null
        speedTracker.reset()
        cancelNotification()
    }

    /**
     * 启动（或复用）全局唯一的通知刷新循环。幂等，可被 Worker 反复调用。
     */
    @Synchronized
    fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch { tickerLoop() }
    }

    /** Worker 收到进度回调时调用，确保刷新循环在跑（幂等）。开关关闭时直接跳过。 */
    fun onProgress() {
        if (preferenceEnabled) startTicker()
    }

    /** 供 [androidx.work.CoroutineWorker.getForegroundInfo] / `setForeground` 使用。 */
    suspend fun buildForegroundInfo(): ForegroundInfo {
        val tasks = try {
            repository.observeAllTasks().first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 读库失败只降级成空统计，不让前台通知/Worker 因此失败
            Log.w(TAG, "读取下载任务失败，使用空统计构造通知", e)
            emptyList()
        }
        val stats = computeStats(tasks, pagesPerSecond = 0f)
        val notification = buildNotification(stats)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                DOWNLOAD_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(DOWNLOAD_NOTIFICATION_ID, notification)
        }
    }

    fun cancelNotification() {
        runCatching {
            NotificationManagerCompat.from(context).cancel(DOWNLOAD_NOTIFICATION_ID)
        }.onFailure { Log.w(TAG, "取消下载通知失败", it) }
    }

    // ── 内部实现 ────────────────────────────────────────────────────────────

    private suspend fun tickerLoop() {
        var consecutiveFailures = 0
        try {
            while (currentCoroutineContext().isActive) {
                val keepGoing = try {
                    tickOnce().also { consecutiveFailures = 0 }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // 读偏好/读库/构造通知失败：记日志后按退避重试，不让异常打断刷新循环
                    consecutiveFailures++
                    Log.w(TAG, "刷新下载通知失败（第 $consecutiveFailures 次），稍后重试", e)
                    true
                }
                if (!keepGoing) break
                val delayMs = if (consecutiveFailures == 0) {
                    TICK_INTERVAL_MS
                } else {
                    (TICK_INTERVAL_MS shl consecutiveFailures.coerceAtMost(5))
                        .coerceAtMost(MAX_RETRY_DELAY_MS)
                }
                delay(delayMs)
            }
        } finally {
            speedTracker.reset()
            val self = currentCoroutineContext()[Job]
            if (tickerJob === self) tickerJob = null
        }
    }

    /** 执行一次刷新；返回 false 表示该结束循环（开关关闭或没有下载中任务）。 */
    private suspend fun tickOnce(): Boolean {
        val enabled = userPreferencesDataSource.userData.first()
            .download.showDownloadNotification
        if (!enabled) return false

        val tasks = repository.observeAllTasks().first()
        val stats = computeStats(
            tasks = tasks,
            pagesPerSecond = speedTracker
                .sample(tasks.filter { it.status == DownloadStatus.DOWNLOADING }, System.currentTimeMillis())
                .totalSpeedPagesPerSec(),
        )
        if (stats.downloading == 0) {
            cancelNotification()
            return false
        }

        notifyIfPermitted(buildNotification(stats))
        return true
    }

    private fun computeStats(
        tasks: List<DownloadTask>,
        pagesPerSecond: Float,
    ): DownloadNotificationStats {
        val unfinished = tasks.filter { task ->
            task.status == DownloadStatus.PENDING ||
                task.status == DownloadStatus.DOWNLOADING ||
                task.status == DownloadStatus.WAITING_FOR_NETWORK ||
                task.status == DownloadStatus.FAILED
        }
        return DownloadNotificationStats(
            downloading = unfinished.count { it.status == DownloadStatus.DOWNLOADING },
            pending = unfinished.count { it.status == DownloadStatus.PENDING },
            waitingForNetwork = unfinished.count { it.status == DownloadStatus.WAITING_FOR_NETWORK },
            failed = unfinished.count { it.status == DownloadStatus.FAILED },
            downloadedPages = unfinished.sumOf { it.downloadedPages },
            totalPages = unfinished.sumOf { it.totalPages },
            pagesPerSecond = pagesPerSecond,
        )
    }

    private fun buildNotification(stats: DownloadNotificationStats): Notification {
        ensureChannel()

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val percent = if (stats.totalPages > 0) {
            (stats.downloadedPages * 100 / stats.totalPages).coerceIn(0, 100)
        } else {
            0
        }

        val title = "正在下载 ${stats.downloading} 个任务"
        // 口径：只统计未完成（未完成/下载中/等待网络/失败）的章节，
        // 已完成章节会从分子分母同时移除，所以文案明确写“未完成章节”。
        val text = "未完成章节 已下载 ${stats.downloadedPages}/${stats.totalPages} 页 ($percent%) · " +
            "速度 ${formatDownloadSpeed(stats.pagesPerSecond)} 页/秒"
        val summary = "待下载 ${stats.pending} · 等待 ${stats.waitingForNetwork} · 失败 ${stats.failed}"

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(summary)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }

        if (stats.totalPages > 0) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            val systemNotificationManager =
                context.getSystemService(NotificationManager::class.java) ?: return
            if (systemNotificationManager.getNotificationChannel(CHANNEL_ID) != null) return

            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            systemNotificationManager.createNotificationChannel(channel)
        }.onFailure { Log.w(TAG, "创建下载通知渠道失败", it) }
    }

    @SuppressLint("MissingPermission")
    private fun notifyIfPermitted(notification: Notification) {
        if (!notificationsPermitted()) return
        runCatching {
            NotificationManagerCompat.from(context).notify(DOWNLOAD_NOTIFICATION_ID, notification)
        }.onFailure { Log.w(TAG, "更新下载通知失败", it) }
    }

    private fun notificationsPermitted(): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return true
    }
}

/** 常驻通知展示所需的聚合统计。 */
data class DownloadNotificationStats(
    val downloading: Int,
    val pending: Int,
    val waitingForNetwork: Int,
    val failed: Int,
    val downloadedPages: Int,
    val totalPages: Int,
    val pagesPerSecond: Float,
)
