package com.shizq.bika

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.StrictMode
import android.os.StrictMode.ThreadPolicy.Builder
import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.shizq.bika.core.common.BikaLog
import com.shizq.bika.core.coroutine.ApplicationScope
import com.shizq.bika.core.download.domain.RestoreDownloadTasksUseCase
import com.shizq.bika.core.download.monitor.NetworkMonitor
import com.shizq.bika.core.download.notification.DownloadNotificationManager
import com.shizq.bika.core.download.scheduler.DownloadScheduler
import com.shizq.bika.core.logging.LoggingConfigurator
import com.shizq.bika.sync.initializers.Sync
import com.shizq.bika.util.ProfileVerifierLogger
import dagger.hilt.android.HiltAndroidApp
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.io.File

@HiltAndroidApp
class BikaApplication : Application(), SingletonImageLoader.Factory {
    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var profileVerifierLogger: ProfileVerifierLogger

    @Inject
    lateinit var restoreDownloadTasksUseCase: RestoreDownloadTasksUseCase

    @Inject
    lateinit var downloadScheduler: DownloadScheduler

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    @Inject
    lateinit var downloadNotificationManager: DownloadNotificationManager

    @Inject
    @field:ApplicationScope
    lateinit var applicationScope: CoroutineScope

    private val logger = KotlinLogging.logger("BikaApplication")

    override fun onCreate() {
        super.onCreate()
        initializeLogging()
//        setStrictModePolicy()
        Sync.initialize(this)
        // 启动恢复：把上次遗留的 DOWNLOADING 任务全量重置回 PENDING 并触发调度
        // （已取代旧的 Download.initialize(this)，后者只入队 dispatch 不会回滚卡死状态）
        applicationScope.launch {
            runCatching { restoreDownloadTasksUseCase() }
                .onFailure { logger.error(it) { "恢复下载任务失败" } }
        }
        observeNetworkForDownloads()
        downloadNotificationManager.startObservingPreference()
        profileVerifierLogger()
        setupGlobalExceptionHandler()
        logger.info { "Application initialized successfully" }
    }

    /**
     * 网络恢复时加速重新调度等待中的下载任务。
     *
     * `isOnline` 自带 `.onStart { emit(isConnected()) }`，用 `drop(1)` 跳过启动首帧，
     * 避免与 [restoreDownloadTasksUseCase] 重复触发。
     * 仅 Wi‑Fi 场景由 dispatch worker 的 60 秒轮询兜底。
     */
    private fun observeNetworkForDownloads() {
        applicationScope.launch {
            networkMonitor.isOnline
                .distinctUntilChanged()
                .drop(1)
                .filter { it }
                .collect {
                    runCatching { downloadScheduler.onNetworkAvailable() }
                        .onFailure { e -> logger.warn(e) { "网络恢复触发下载调度失败" } }
                }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    /**
     * Return true if the application is debuggable.
     */
    private fun isDebuggable(): Boolean {
        return (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    /**
     * Set a thread policy that detects all potential problems on the main thread, such as network
     * and disk access.
     *
     * If a problem is found, the offending call will be logged and the application will be killed.
     */
    private fun setStrictModePolicy() {
        if (!isDebuggable()) return
        StrictMode.setThreadPolicy(
            Builder()
                .detectAll()
                .penaltyLog()
                .build(),
        )
    }

    private fun initializeLogging() {
        try {
            val logsDir = getLogsDir()
            // 「本地日志」开关由 MainActivity 读到偏好后再打开；在那之前只有 ERROR 落盘
            BikaLog.init(this, false)
            LoggingConfigurator.configureLogging(logsDir, verboseLogcat = isDebuggable())
            logger.info { "Logging initialized at: ${logsDir.absolutePath}" }
        } catch (e: Exception) {
            Log.e("BikaApplication", "Failed to initialize logging", e)
        }
    }

    private fun getLogsDir(): File {
        val logsDir = applicationContext.filesDir.resolve("logs")
        if (!logsDir.exists() && !logsDir.mkdirs()) {
            Log.w("BikaApplication", "Failed to create logs directory: ${logsDir.absolutePath}")
        }
        return logsDir
    }

    private fun setupGlobalExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                logger.error(throwable) {
                    "FATAL EXCEPTION on thread: ${thread.name}"
                }
            } catch (e: Exception) {
                Log.e("BikaApplication", "Failed to log uncaught exception", e)
            } finally {
                defaultHandler?.uncaughtException(thread, throwable) ?: run {
                    Log.e(
                        "BikaApplication",
                        "No default exception handler, killing process",
                        throwable
                    )
                    Process.killProcess(Process.myPid())
                }
            }
        }
    }
}
