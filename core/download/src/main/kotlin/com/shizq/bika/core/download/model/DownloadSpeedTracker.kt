package com.shizq.bika.core.download.model

/**
 * 下载速度采样器（页/秒）。
 *
 * 以 `downloadedPages` 前后两次快照相减除以时间间隔得到每个任务的速度：
 * 只对前后两次采样都处于 DOWNLOADING 的任务累计增量（新出现的任务增量视为 0），
 * 既避免任务被删除时总页数突降出现负数，也避免断点续传/导入 CBZ 刚进入
 * DOWNLOADING 时已有页数瞬间产生离谱峰值。
 *
 * 纯 Kotlin 逻辑，不依赖 Android，便于单测。
 */
class DownloadSpeedTracker {

    private var prevPages: Map<String, Int> = emptyMap()
    private var prevAtMs: Long = 0L

    /**
     * 采样一次，返回 `taskId -> 页/秒`。首次采样或时间未推进时返回空 Map。
     *
     * @param downloadingTasks 当前处于 DOWNLOADING 状态的任务快照
     */
    fun sample(downloadingTasks: List<DownloadTask>, nowMs: Long): Map<String, Float> {
        val current = downloadingTasks.associate { it.id to it.downloadedPages }
        val lastPages = prevPages
        val lastAtMs = prevAtMs
        prevPages = current
        prevAtMs = nowMs

        if (lastAtMs == 0L || nowMs <= lastAtMs) return emptyMap()
        val elapsedSec = (nowMs - lastAtMs) / 1000.0
        if (elapsedSec <= 0.0) return emptyMap()

        return current.mapValues { (taskId, pages) ->
            val previous = lastPages[taskId] ?: pages
            val delta = (pages - previous).coerceAtLeast(0)
            (delta / elapsedSec).toFloat()
        }
    }

    fun reset() {
        prevPages = emptyMap()
        prevAtMs = 0L
    }
}

/** 把按任务的速度表聚合为总速度（页/秒）。 */
fun Map<String, Float>.totalSpeedPagesPerSec(): Float =
    values.sum().coerceAtLeast(0f)
