package com.shizq.bika.feature.settings.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shizq.bika.core.common.BikaLog
import com.shizq.bika.core.coroutine.ApplicationScope
import com.shizq.bika.core.data.repository.AuthRepository
import com.shizq.bika.core.data.repository.ImageCacheRepository
import com.shizq.bika.core.data.repository.UserPreferencesRepository
import com.shizq.bika.core.data.repository.UserRepository
import com.shizq.bika.core.download.scheduler.DownloadScheduler
import com.shizq.bika.core.message.MessageReporter
import com.shizq.bika.core.model.theme.DarkThemeConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    private val userPreferences: UserPreferencesRepository,
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val imageCache: ImageCacheRepository,
    private val messageReporter: MessageReporter,
    private val downloadScheduler: DownloadScheduler,
) : ViewModel() {
    val settingsUiState = userPreferences.userData.map {
        SettingsUiState.Success(
            darkThemeConfig = it.theme.darkThemeConfig,
            autoCheckIn = it.app.autoCheckIn,
            fontScale = it.app.fontScale,
            isLoggingEnabled = it.network.isLoggingEnabled,
            downloadOverWifiOnly = it.download.overWifiOnly,
            maxConcurrentDownloads = it.download.maxConcurrentDownloads,
            showDownloadNotification = it.download.showDownloadNotification,
            secureScreenEnabled = it.app.secureScreenEnabled,
            usePredictiveBack = it.app.predictiveBackEnabled,
            continuousScrollEnabled = it.app.continuousScrollEnabled,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        SettingsUiState.Loading
    )

    private val _cacheSize = MutableStateFlow("计算中...")
    val cacheSize: StateFlow<String> = _cacheSize.asStateFlow()

    init {
        updateCacheSize()
    }

    /**
     * 使用 ApplicationScope：确保退出登录时即使页面已销毁，清除操作也能完成。
     *
     * 先清 token 再清资料缓存：token 是决定登录态的那一份数据，必须优先落盘。
     * 资料缓存清理失败只会让下一个账号在联网前短暂看到上一个账号的资料卡，
     * 不该因此把整个登出流程带崩。
     */
    fun logout() {
        scope.launch {
            authRepository.logout()
            runCatching { userRepository.clearUserProfileSnapshot() }
                .onFailure { logger.warn(it) { "登出时清理资料缓存失败" } }
        }
    }

    suspend fun getAuthToken(): String? = authRepository.currentToken()

    fun updateDarkThemeConfig(config: DarkThemeConfig) {
        viewModelScope.launch {
            userPreferences.setDarkThemeConfig(config)
        }
    }

    fun updateAutoCheckIn(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setAutoCheckIn(enabled)
        }
    }

    fun updateFontScale(scale: Float) {
        viewModelScope.launch {
            userPreferences.setFontScale(scale)
        }
    }

    fun updateIsLoggingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setIsLoggingEnabled(enabled)
        }
    }

    fun updateSecureScreenEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setSecureScreenEnabled(enabled)
        }
    }

    fun updateUsePredictiveBack(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setUsePredictiveBack(enabled)
        }
    }

    fun updateDownloadOverWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setDownloadOverWifiOnly(enabled)
            if (!enabled) {
                // 关闭“仅 Wi‑Fi 下载”后，处于 WAITING_FOR_NETWORK(WIFI_REQUIRED) 的任务应尽快恢复
                downloadScheduler.onNetworkAvailable()
            }
        }
    }

    fun updateShowDownloadNotification(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setShowDownloadNotification(enabled)
        }
    }

    fun updateContinuousScrollEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPreferences.setContinuousScrollEnabled(enabled)
        }
    }

    fun updateMaxConcurrentDownloads(count: Int) {
        viewModelScope.launch {
            userPreferences.setMaxConcurrentDownloads(count)
        }
    }

    fun clearLogs() {
        BikaLog.clearLogs()
    }

    suspend fun getLogsContent(): String =
        withContext(Dispatchers.IO) {
            try {
                val logFile = BikaLog.getLogFile()
                if (logFile != null && logFile.exists()) {
                    val lines = logFile.readLines()
                    if (lines.size > 2000) {
                        "【日志已截断，仅展示最后 2000 行】\n\n" + lines.takeLast(2000)
                            .joinToString("\n")
                    } else {
                        lines.joinToString("\n")
                    }
                } else {
                    ""
                }
            } catch (e: Exception) {
                BikaLog.e(TAG, "读取日志失败", e)
                "读取日志失败: ${e.localizedMessage}"
            }
        }

    /**
     * 在后台线程更新缓存大小，并更新 StateFlow
     */
    fun updateCacheSize() {
        viewModelScope.launch {
            val size = imageCache.diskCacheSize()
            _cacheSize.value = formatBytes(size)
        }
    }

    /**
     * 在后台线程清理缓存，并在完成后刷新缓存大小
     */
    fun clearCache() {
        viewModelScope.launch {
            imageCache.clear()
            updateCacheSize()
        }
    }

    companion object {
        private const val TAG = "SettingsViewModel"
        private val logger = KotlinLogging.logger { "SettingsViewModel" }
    }
}

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Success(
        val darkThemeConfig: DarkThemeConfig,
        val autoCheckIn: Boolean,
        val fontScale: Float,
        val isLoggingEnabled: Boolean,
        val downloadOverWifiOnly: Boolean,
        val maxConcurrentDownloads: Int,
        val showDownloadNotification: Boolean,
        val secureScreenEnabled: Boolean,
        val usePredictiveBack: Boolean,
        val continuousScrollEnabled: Boolean,
    ) : SettingsUiState
}

/**
 * 将字节数格式化为可读的字符串 (B, KB, MB, GB)。
 *
 * 提取为顶层纯函数以便单独进行单元测试，不依赖 [SettingsViewModel] 的构造参数。
 */
internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val decimalFormat = DecimalFormat("#.##", DecimalFormatSymbols(Locale.US))
    val kb = bytes / 1024.0
    if (kb < 1024) return "${decimalFormat.format(kb)} KB"
    val mb = kb / 1024.0
    if (mb < 1024) return "${decimalFormat.format(mb)} MB"
    val gb = mb / 1024.0
    return "${decimalFormat.format(gb)} GB"
}
