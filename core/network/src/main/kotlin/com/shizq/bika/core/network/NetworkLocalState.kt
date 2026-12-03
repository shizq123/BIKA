package com.shizq.bika.core.network

import kotlinx.coroutines.flow.Flow

/**
 * 网络层对「本地持久化状态」的全部诉求。
 *
 * 网络模块只声明它需要什么，不关心这些值存在哪里：实现由上层（core:data）
 * 对接 DataStore 后通过 Hilt 绑定进来。这样 core:network 不再依赖 core:datastore，
 * 存储格式的变化不会波及网络层，网络层也能在没有 DataStore 的环境里单独测试。
 */

/** 会话 token 的读取与清除。 */
interface SessionTokenStore {
    /** 当前登录 token；未登录时为 null。每次请求签名时调用。 */
    suspend fun currentToken(): String?

    /** 清除 token（服务端判定会话失效时调用）。只清 token，不动用户名与密码。 */
    suspend fun clearToken()
}

/** 用户配置的直连 IP 与分流线路。 */
interface DnsSettingsSource {
    /** 直连 IP 配置；配置变化时发射新值。 */
    val directDnsHosts: Flow<DirectDnsHosts>

    /** 当前选中的分流线路标识（telecom / unicom / mobile 等）。 */
    suspend fun activeLine(): String
}

/**
 * @property apiHosts API 域名的直连 IP，空集合表示走系统 DNS
 * @property imageHosts 图片域名的直连 IP，空集合表示走系统 DNS
 */
data class DirectDnsHosts(
    val apiHosts: Set<String>,
    val imageHosts: Set<String>,
)
