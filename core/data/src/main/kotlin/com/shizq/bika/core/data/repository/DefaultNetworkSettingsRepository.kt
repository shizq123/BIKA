package com.shizq.bika.core.data.repository

import com.shizq.bika.core.datastore.UpdatePreferenceDataSource
import com.shizq.bika.core.datastore.UserPreferencesDataSource
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.dns.DnsHostResolver
import com.shizq.bika.core.network.dns.HostLatencyProbe
import com.shizq.bika.core.network.image.ImageCacheManager
import jakarta.inject.Inject

class DefaultNetworkSettingsRepository @Inject constructor(
    private val network: BikaDataSource,
    private val dnsHostResolver: DnsHostResolver,
    private val hostLatencyProbe: HostLatencyProbe,
    private val userPreferences: UserPreferencesDataSource,
) : NetworkSettingsRepository {

    override suspend fun resolveDnsCandidates(): List<DnsCandidate> =
        dnsHostResolver.resolveHosts().map {
            DnsCandidate(ip = it.ip, lineName = it.lineName, domain = it.domain)
        }

    // HostLatencyProbe.UNREACHABLE 与 NetworkSettingsRepository.UNREACHABLE 同为 Long.MAX_VALUE，
    // 这里直接透传
    override suspend fun measureLatency(ip: String): Long = hostLatencyProbe.measureLatency(ip)

    override suspend fun refreshBootstrapDns() {
        val config = network.getBootstrapConfig()
        userPreferences.setDns(config.addresses.toSet())
    }
}

class CoilImageCacheRepository @Inject constructor(
    private val imageCacheManager: ImageCacheManager,
) : ImageCacheRepository {
    override suspend fun diskCacheSize(): Long = imageCacheManager.diskCacheSize()

    override suspend fun clear() = imageCacheManager.clear()
}

class DataStoreUpdatePromptRepository @Inject constructor(
    private val dataSource: UpdatePreferenceDataSource,
) : UpdatePromptRepository {
    override suspend fun getIgnoredVersionCode(): Long? = dataSource.getIgnoredVersionCode()

    override suspend fun setIgnoredVersionCode(versionCode: Long) =
        dataSource.setIgnoredVersionCode(versionCode)

    override suspend fun getLastPromptTimeMillis(): Long? = dataSource.getLastPromptTimeMillis()

    override suspend fun setLastPromptTimeMillis(timeMillis: Long) =
        dataSource.setLastPromptTimeMillis(timeMillis)
}
