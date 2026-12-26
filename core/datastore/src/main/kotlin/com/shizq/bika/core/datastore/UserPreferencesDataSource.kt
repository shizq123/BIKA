package com.shizq.bika.core.datastore

import androidx.datastore.core.DataStore
import com.shizq.bika.core.model.BookSpreadsMode
import com.shizq.bika.core.model.Channel
import com.shizq.bika.core.model.FavoriteTag
import com.shizq.bika.core.model.preferences.UserPreferences
import com.shizq.bika.core.model.reader.ReadingMode
import com.shizq.bika.core.model.reader.ScreenOrientation
import com.shizq.bika.core.model.reader.TapZoneLayout
import com.shizq.bika.core.model.theme.DarkThemeConfig
import jakarta.inject.Inject
import kotlinx.coroutines.flow.Flow

class UserPreferencesDataSource @Inject constructor(
    private val userPreferences: DataStore<UserPreferences>,
) {
    val userData: Flow<UserPreferences> = userPreferences.data

    private suspend inline fun edit(crossinline block: (UserPreferences) -> UserPreferences) {
        userPreferences.updateData { block(it) }
    }

    suspend fun setReadingMode(mode: ReadingMode) = edit {
        it.copy(reader = it.reader.copy(readingMode = mode))
    }

    suspend fun setScreenOrientation(orientation: ScreenOrientation) = edit {
        it.copy(reader = it.reader.copy(screenOrientation = orientation))
    }

    suspend fun setTapZoneLayout(layout: TapZoneLayout) = edit {
        it.copy(reader = it.reader.copy(tapZoneLayout = layout))
    }

    suspend fun setIsVolumeKeyNavigation(enabled: Boolean) = edit {
        it.copy(reader = it.reader.copy(volumeKeyNavigationEnabled = enabled))
    }

    suspend fun updateChannels(channels: List<Channel>) = edit {
        it.copy(dashboard = it.dashboard.copy(channels = channels))
    }

    suspend fun setPreloadCount(count: Int) = edit {
        it.copy(reader = it.reader.copy(preloadCount = count))
    }

    suspend fun setDarkThemeConfig(config: DarkThemeConfig) = edit {
        it.copy(theme = it.theme.copy(darkThemeConfig = config))
    }

    suspend fun setAutoCheckIn(enabled: Boolean) = edit {
        it.copy(app = it.app.copy(autoCheckIn = enabled))
    }

    suspend fun setDns(dns: Set<String>) = edit {
        it.copy(
            network = it.network.copy(
                dns = it.network.dns.copy(
                    apiDnsHosts = it.network.dns.apiDnsHosts + dns,
                    imageDnsHosts = it.network.dns.imageDnsHosts + dns,
                ),
            ),
        )
    }

    suspend fun overwriteDns(dns: Set<String>) = edit {
        it.copy(
            network = it.network.copy(
                dns = it.network.dns.copy(apiDnsHosts = dns, imageDnsHosts = dns),
            ),
        )
    }

    suspend fun updateDnsSettings(
        apiDns: Set<String>,
        imageDns: Set<String>,
        activeDnsLine: String
    ) = edit {
        it.copy(
            network = it.network.copy(
                dns = it.network.dns.copy(
                    apiDnsHosts = apiDns,
                    imageDnsHosts = imageDns,
                    activeLine = activeDnsLine,
                ),
            ),
        )
    }

    suspend fun setFontScale(scale: Float) = edit {
        it.copy(app = it.app.copy(fontScale = scale))
    }

    suspend fun setIsLoggingEnabled(enabled: Boolean) = edit {
        it.copy(network = it.network.copy(isLoggingEnabled = enabled))
    }

    suspend fun setDownloadOverWifiOnly(enabled: Boolean) = edit {
        it.copy(download = it.download.copy(overWifiOnly = enabled))
    }

    suspend fun setMaxConcurrentDownloads(count: Int) = edit {
        it.copy(download = it.download.copy(maxConcurrentDownloads = count))
    }

    suspend fun setShowDownloadNotification(enabled: Boolean) = edit {
        it.copy(download = it.download.copy(showDownloadNotification = enabled))
    }

    suspend fun setEyeCareEnabled(enabled: Boolean) = edit {
        it.copy(reader = it.reader.copy(eyeCare = it.reader.eyeCare.copy(enabled = enabled)))
    }

    suspend fun setEyeCareDarkness(darkness: Float) = edit {
        it.copy(reader = it.reader.copy(eyeCare = it.reader.eyeCare.copy(darkness = darkness)))
    }

    suspend fun setAutoScrollEnabled(enabled: Boolean) = edit {
        it.copy(reader = it.reader.copy(autoScroll = it.reader.autoScroll.copy(enabled = enabled)))
    }

    suspend fun setAutoScrollSpeed(speed: Int) = edit {
        it.copy(reader = it.reader.copy(autoScroll = it.reader.autoScroll.copy(speed = speed)))
    }

    suspend fun setBookSpreadsMode(mode: BookSpreadsMode) = edit {
        it.copy(reader = it.reader.copy(bookSpreadsMode = mode))
    }

    suspend fun setMagnifierEnabled(enabled: Boolean) = edit {
        it.copy(reader = it.reader.copy(magnifierEnabled = enabled))
    }

    suspend fun setStatusBarCapsuleEnabled(enabled: Boolean) = edit {
        it.copy(reader = it.reader.copy(statusBarCapsuleEnabled = enabled))
    }

    suspend fun setSecureScreenEnabled(enabled: Boolean) = edit {
        it.copy(app = it.app.copy(secureScreenEnabled = enabled))
    }

    suspend fun setExcludeTopicsGlobal(enabled: Boolean) = edit {
        it.copy(filter = it.filter.copy(globalTopicBlockEnabled = enabled))
    }

    /**
     * 一次性开启全局主题屏蔽并合并写入当前页面待升级的主题列表。
     * 拆成两次写入会让观察者看到「已开启但主题仍是旧值」的中间态；保留已有全局主题避免意外覆盖。
     */
    suspend fun enableGlobalTopicBlock(topics: List<String>) = edit {
        val merged = if (topics.isEmpty()) {
            it.filter.globalBlockedTopics
        } else {
            (it.filter.globalBlockedTopics + topics).distinct()
        }
        it.copy(
            filter = it.filter.copy(
                globalTopicBlockEnabled = true,
                globalBlockedTopics = merged,
            ),
        )
    }

    suspend fun setGlobalExcludedTopics(topics: List<String>) = edit {
        it.copy(filter = it.filter.copy(globalBlockedTopics = topics))
    }

    /**
     * 以原子的读-改-写方式更新全局排除主题。
     * 相比先取快照再 [setGlobalExcludedTopics]，可避免并发调用时的更新丢失。
     */
    suspend fun updateGlobalExcludedTopics(
        transform: (List<String>) -> List<String>,
    ) = edit {
        it.copy(
            filter = it.filter.copy(
                globalBlockedTopics = transform(it.filter.globalBlockedTopics),
            ),
        )
    }

    /** 切换单个全局排除主题的选中状态。 */
    suspend fun toggleGlobalExcludedTopic(topic: String) = updateGlobalExcludedTopics { topics ->
        if (topic in topics) topics - topic else topics + topic
    }

    suspend fun setReadingStatusGlobal(enabled: Boolean) = edit {
        it.copy(filter = it.filter.copy(globalReadingStatusEnabled = enabled))
    }

    /**
     * 一次性开启全局阅读状态筛选并合并写入当前页面已选状态集合，避免覆盖历史选择或产生中间态。
     */
    suspend fun enableGlobalReadingStatus(statuses: Set<String>) = edit {
        val merged = if (statuses.isEmpty()) {
            it.filter.globalReadingStatuses
        } else {
            it.filter.globalReadingStatuses + statuses
        }
        it.copy(
            filter = it.filter.copy(
                globalReadingStatusEnabled = true,
                globalReadingStatuses = merged,
            ),
        )
    }

    /** 原子切换单个全局阅读状态的选中状态。 */
    suspend fun toggleGlobalReadingStatus(status: String) = edit {
        val current = it.filter.globalReadingStatuses
        val updated = if (status in current) current - status else current + status
        it.copy(filter = it.filter.copy(globalReadingStatuses = updated))
    }

    suspend fun updateFavoriteTags(tags: List<FavoriteTag>) = edit {
        it.copy(filter = it.filter.copy(favoriteTags = tags))
    }

    /**
     * 以原子的读-改-写方式更新收藏标签。
     * [transform] 在 DataStore 的事务内执行，因此必须是纯函数且不可阻塞。
     */
    suspend fun updateFavoriteTags(
        transform: (List<FavoriteTag>) -> List<FavoriteTag>,
    ) = edit {
        it.copy(filter = it.filter.copy(favoriteTags = transform(it.filter.favoriteTags)))
    }

    suspend fun setUsePredictiveBack(enabled: Boolean) = edit {
        it.copy(app = it.app.copy(predictiveBackEnabled = enabled))
    }

    suspend fun addBlockedTag(tag: String) = edit {
        it.copy(filter = it.filter.copy(blockedTags = it.filter.blockedTags + tag))
    }

    suspend fun removeBlockedTag(tag: String) = edit {
        it.copy(filter = it.filter.copy(blockedTags = it.filter.blockedTags - tag))
    }

    suspend fun setContinuousScrollEnabled(enabled: Boolean) = edit {
        it.copy(app = it.app.copy(continuousScrollEnabled = enabled))
    }
}
