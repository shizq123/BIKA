package com.shizq.bika.core.data.repository

import com.shizq.bika.core.datastore.UserPreferencesDataSource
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

/** [UserPreferencesRepository] 的 DataStore 实现：逐项转发给 [UserPreferencesDataSource]。 */
class DataStoreUserPreferencesRepository @Inject constructor(
    private val dataSource: UserPreferencesDataSource,
) : UserPreferencesRepository {

    override val userData: Flow<UserPreferences> = dataSource.userData

    override suspend fun setReadingMode(mode: ReadingMode) = dataSource.setReadingMode(mode)

    override suspend fun setScreenOrientation(orientation: ScreenOrientation) =
        dataSource.setScreenOrientation(orientation)

    override suspend fun setTapZoneLayout(layout: TapZoneLayout) = dataSource.setTapZoneLayout(layout)

    override suspend fun setIsVolumeKeyNavigation(enabled: Boolean) =
        dataSource.setIsVolumeKeyNavigation(enabled)

    override suspend fun setPreloadCount(count: Int) = dataSource.setPreloadCount(count)

    override suspend fun setEyeCareEnabled(enabled: Boolean) = dataSource.setEyeCareEnabled(enabled)

    override suspend fun setEyeCareDarkness(darkness: Float) = dataSource.setEyeCareDarkness(darkness)

    override suspend fun setAutoScrollEnabled(enabled: Boolean) = dataSource.setAutoScrollEnabled(enabled)

    override suspend fun setAutoScrollSpeed(speed: Int) = dataSource.setAutoScrollSpeed(speed)

    override suspend fun setBookSpreadsMode(mode: BookSpreadsMode) = dataSource.setBookSpreadsMode(mode)

    override suspend fun setMagnifierEnabled(enabled: Boolean) = dataSource.setMagnifierEnabled(enabled)

    override suspend fun setStatusBarCapsuleEnabled(enabled: Boolean) =
        dataSource.setStatusBarCapsuleEnabled(enabled)

    override suspend fun setDarkThemeConfig(config: DarkThemeConfig) = dataSource.setDarkThemeConfig(config)

    override suspend fun setFontScale(scale: Float) = dataSource.setFontScale(scale)

    override suspend fun setAutoCheckIn(enabled: Boolean) = dataSource.setAutoCheckIn(enabled)

    override suspend fun setIsLoggingEnabled(enabled: Boolean) = dataSource.setIsLoggingEnabled(enabled)

    override suspend fun setSecureScreenEnabled(enabled: Boolean) = dataSource.setSecureScreenEnabled(enabled)

    override suspend fun setUsePredictiveBack(enabled: Boolean) = dataSource.setUsePredictiveBack(enabled)

    override suspend fun setContinuousScrollEnabled(enabled: Boolean) =
        dataSource.setContinuousScrollEnabled(enabled)

    override suspend fun updateChannels(channels: List<Channel>) = dataSource.updateChannels(channels)

    override suspend fun setDownloadOverWifiOnly(enabled: Boolean) =
        dataSource.setDownloadOverWifiOnly(enabled)

    override suspend fun setMaxConcurrentDownloads(count: Int) = dataSource.setMaxConcurrentDownloads(count)

    override suspend fun setShowDownloadNotification(enabled: Boolean) =
        dataSource.setShowDownloadNotification(enabled)

    override suspend fun updateDnsSettings(
        apiDns: Set<String>,
        imageDns: Set<String>,
        activeDnsLine: String,
    ) = dataSource.updateDnsSettings(apiDns, imageDns, activeDnsLine)

    override suspend fun setExcludeTopicsGlobal(enabled: Boolean) = dataSource.setExcludeTopicsGlobal(enabled)

    override suspend fun enableGlobalTopicBlock(topics: List<String>) =
        dataSource.enableGlobalTopicBlock(topics)

    override suspend fun toggleGlobalExcludedTopic(topic: String) =
        dataSource.toggleGlobalExcludedTopic(topic)

    override suspend fun setReadingStatusGlobal(enabled: Boolean) = dataSource.setReadingStatusGlobal(enabled)

    override suspend fun enableGlobalReadingStatus(statuses: Set<String>) =
        dataSource.enableGlobalReadingStatus(statuses)

    override suspend fun toggleGlobalReadingStatus(status: String) =
        dataSource.toggleGlobalReadingStatus(status)

    override suspend fun updateFavoriteTags(transform: (List<FavoriteTag>) -> List<FavoriteTag>) =
        dataSource.updateFavoriteTags(transform)

    override suspend fun addBlockedTag(tag: String) = dataSource.addBlockedTag(tag)

    override suspend fun removeBlockedTag(tag: String) = dataSource.removeBlockedTag(tag)
}
