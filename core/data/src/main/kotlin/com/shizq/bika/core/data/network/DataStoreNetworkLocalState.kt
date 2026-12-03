package com.shizq.bika.core.data.network

import com.shizq.bika.core.datastore.UserCredentialsDataSource
import com.shizq.bika.core.datastore.UserPreferencesDataSource
import com.shizq.bika.core.network.DirectDnsHosts
import com.shizq.bika.core.network.DnsSettingsSource
import com.shizq.bika.core.network.SessionTokenStore
import jakarta.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 网络层声明的本地状态接口在 DataStore 上的实现。
 *
 * 放在 data 层：它同时认识网络层的接口与存储层的数据源，是两者唯一的交汇点，
 * core:network 因此不必依赖 core:datastore。
 */
internal class DataStoreSessionTokenStore @Inject constructor(
    private val credentials: UserCredentialsDataSource,
) : SessionTokenStore {
    override suspend fun currentToken(): String? = credentials.currentToken()

    override suspend fun clearToken() = credentials.setToken(null)
}

internal class DataStoreDnsSettingsSource @Inject constructor(
    private val userPreferences: UserPreferencesDataSource,
) : DnsSettingsSource {
    override val directDnsHosts: Flow<DirectDnsHosts> = userPreferences.userData.map {
        DirectDnsHosts(
            apiHosts = it.network.dns.apiDnsHosts,
            imageHosts = it.network.dns.imageDnsHosts,
        )
    }

    override suspend fun activeLine(): String = userPreferences.userData.first().network.dns.activeLine
}
