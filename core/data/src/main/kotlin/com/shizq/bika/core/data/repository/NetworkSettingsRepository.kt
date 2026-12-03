package com.shizq.bika.core.data.repository

/**
 * 直连 IP（分流）相关的网络设置：候选 IP 的获取、测速，以及引导配置的同步。
 *
 * 设置页与后台同步任务通过它工作，不直接接触网络层的解析器、探测器与数据源。
 */
interface NetworkSettingsRepository {
    /** 拉取所有受支持域名的直连候选 IP；单个域名失败时该域名返回空，不抛异常。 */
    suspend fun resolveDnsCandidates(): List<DnsCandidate>

    /**
     * 测量到 [ip] 的握手延迟（毫秒）。
     * @return 不可达或超时时返回 [UNREACHABLE]
     */
    suspend fun measureLatency(ip: String): Long

    /**
     * 从引导服务器拉取默认直连 IP 并写入偏好。
     *
     * 网络失败时抛出异常，由调用方决定是否重试。
     */
    suspend fun refreshBootstrapDns()

    companion object {
        /** [measureLatency] 表示不可达 / 超时的哨兵值 */
        const val UNREACHABLE: Long = Long.MAX_VALUE
    }
}

/**
 * 一个直连候选 IP。
 *
 * @property lineName 分流线路标识（telecom / unicom / mobile / overseas 等）
 * @property domain 该 IP 服务的目标域名，取值为 [DnsDomains] 之一
 */
data class DnsCandidate(
    val ip: String,
    val lineName: String,
    val domain: String,
)

/** 直连涉及的域名，用于区分候选 IP 是给 API 还是给图片用的。 */
object DnsDomains {
    /** 图片存储域名 */
    const val IMAGE = "picacomic.com"

    /** API 域名 */
    const val API = "picaapi.picacomic.com"
}

/** 图片缓存的占用量查询与清理。 */
interface ImageCacheRepository {
    /** 当前磁盘缓存占用字节数，无磁盘缓存时返回 0。 */
    suspend fun diskCacheSize(): Long

    /** 清空内存与磁盘缓存。 */
    suspend fun clear()
}

/** 「更新提示」的免打扰记录。 */
interface UpdatePromptRepository {
    /** 用户选择忽略的版本号；未忽略过时为 null。 */
    suspend fun getIgnoredVersionCode(): Long?

    suspend fun setIgnoredVersionCode(versionCode: Long)

    /** 上一次弹出更新提示的时间（毫秒时间戳）；从未提示过时为 null。 */
    suspend fun getLastPromptTimeMillis(): Long?

    suspend fun setLastPromptTimeMillis(timeMillis: Long)
}
