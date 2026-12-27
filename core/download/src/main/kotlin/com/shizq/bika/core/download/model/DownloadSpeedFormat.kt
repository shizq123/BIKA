package com.shizq.bika.core.download.model

import java.util.Locale

/**
 * 统一的速度文案格式化（页/秒），保留 1 位小数。
 *
 * 速度口径：`Δ已下载页数 / Δ时间`，见 `DownloadSpeedTracker`。
 */
fun formatDownloadSpeed(pagesPerSecond: Float): String =
    String.format(Locale.US, "%.1f", pagesPerSecond.coerceAtLeast(0f))
