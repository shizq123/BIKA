package com.shizq.bika.core.model.preferences

import kotlinx.serialization.Serializable

@Serializable
data class DownloadPreferences(
    val overWifiOnly: Boolean = false,
    val maxConcurrentDownloads: Int = 3,
    /** 通知栏显示下载详情（全局唯一常驻通知 + 前台服务保活），默认关闭 */
    val showDownloadNotification: Boolean = false,
)