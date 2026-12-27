package com.shizq.bika.core.data.repository

import com.shizq.bika.core.model.BookSpreadsMode
import com.shizq.bika.core.model.Channel
import com.shizq.bika.core.model.FavoriteTag
import com.shizq.bika.core.model.preferences.UserPreferences
import com.shizq.bika.core.model.reader.ReadingMode
import com.shizq.bika.core.model.reader.ScreenOrientation
import com.shizq.bika.core.model.reader.TapZoneLayout
import com.shizq.bika.core.model.theme.DarkThemeConfig
import kotlinx.coroutines.flow.Flow

/**
 * 用户偏好的读写入口。
 *
 * 展现层通过它读写偏好，不直接接触 DataStore 的数据源。
 * 每个写方法都是一次原子的读-改-写。
 */
interface UserPreferencesRepository {
    val userData: Flow<UserPreferences>

    // ── 阅读器 ──
    suspend fun setReadingMode(mode: ReadingMode)
    suspend fun setScreenOrientation(orientation: ScreenOrientation)
    suspend fun setTapZoneLayout(layout: TapZoneLayout)
    suspend fun setIsVolumeKeyNavigation(enabled: Boolean)
    suspend fun setPreloadCount(count: Int)
    suspend fun setEyeCareEnabled(enabled: Boolean)
    suspend fun setEyeCareDarkness(darkness: Float)
    suspend fun setAutoScrollEnabled(enabled: Boolean)
    suspend fun setAutoScrollSpeed(speed: Int)
    suspend fun setBookSpreadsMode(mode: BookSpreadsMode)
    suspend fun setMagnifierEnabled(enabled: Boolean)
    suspend fun setStatusBarCapsuleEnabled(enabled: Boolean)

    // ── 应用 ──
    suspend fun setDarkThemeConfig(config: DarkThemeConfig)
    suspend fun setFontScale(scale: Float)
    suspend fun setAutoCheckIn(enabled: Boolean)
    suspend fun setIsLoggingEnabled(enabled: Boolean)
    suspend fun setSecureScreenEnabled(enabled: Boolean)
    suspend fun setUsePredictiveBack(enabled: Boolean)
    suspend fun setContinuousScrollEnabled(enabled: Boolean)
    suspend fun updateChannels(channels: List<Channel>)

    // ── 下载 ──
    suspend fun setDownloadOverWifiOnly(enabled: Boolean)
    suspend fun setMaxConcurrentDownloads(count: Int)
    suspend fun setShowDownloadNotification(enabled: Boolean)

    // ── 网络 ──
    suspend fun updateDnsSettings(apiDns: Set<String>, imageDns: Set<String>, activeDnsLine: String)

    // ── 内容筛选 ──
    suspend fun setExcludeTopicsGlobal(enabled: Boolean)

    /** 一次性开启全局主题屏蔽，并把当前页面已排除的主题并入全局列表。 */
    suspend fun enableGlobalTopicBlock(topics: List<String>)

    /** 切换单个全局排除主题的选中状态。 */
    suspend fun toggleGlobalExcludedTopic(topic: String)

    suspend fun setReadingStatusGlobal(enabled: Boolean)

    /** 一次性开启全局阅读状态筛选，并把当前页面已选的状态并入全局集合。 */
    suspend fun enableGlobalReadingStatus(statuses: Set<String>)

    /** 切换单个全局阅读状态的选中状态。 */
    suspend fun toggleGlobalReadingStatus(status: String)

    /**
     * 以原子的读-改-写方式更新收藏标签。
     * [transform] 在存储事务内执行，必须是纯函数且不可阻塞。
     */
    suspend fun updateFavoriteTags(transform: (List<FavoriteTag>) -> List<FavoriteTag>)

    suspend fun addBlockedTag(tag: String)
    suspend fun removeBlockedTag(tag: String)
}
