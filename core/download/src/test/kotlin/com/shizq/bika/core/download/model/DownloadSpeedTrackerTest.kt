package com.shizq.bika.core.download.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class DownloadSpeedTrackerTest {

    @Test
    fun `首次采样不产生速度`() {
        val tracker = DownloadSpeedTracker()
        val speeds = tracker.sample(listOf(task("a", pages = 10)), nowMs = 1_000L)
        assertTrue(speeds.isEmpty())
    }

    @Test
    fun `按前后两次快照相减得到页速`() {
        val tracker = DownloadSpeedTracker()
        tracker.sample(listOf(task("a", pages = 10), task("b", pages = 0)), nowMs = 1_000L)

        val speeds = tracker.sample(
            listOf(task("a", pages = 14), task("b", pages = 6)),
            nowMs = 3_000L,
        )

        // 2 秒内 a 涨 4 页、b 涨 6 页 → a=2.0, b=3.0
        assertEquals(2.0f, speeds.getValue("a"), 0.001f)
        assertEquals(3.0f, speeds.getValue("b"), 0.001f)
        assertEquals(5.0f, speeds.totalSpeedPagesPerSec(), 0.001f)
    }

    @Test
    fun `新出现的任务不产生离谱峰值`() {
        val tracker = DownloadSpeedTracker()
        tracker.sample(listOf(task("a", pages = 0)), nowMs = 1_000L)

        // b 是新出现的、且一上来就已有 100 页（断点续传 / 导入 CBZ）
        val speeds = tracker.sample(
            listOf(task("a", pages = 2), task("b", pages = 100)),
            nowMs = 2_000L,
        )

        assertEquals(2.0f, speeds.getValue("a"), 0.001f)
        assertEquals(0.0f, speeds.getValue("b"), 0.001f)
    }

    @Test
    fun `页数回退不产生负速度`() {
        val tracker = DownloadSpeedTracker()
        tracker.sample(listOf(task("a", pages = 10)), nowMs = 1_000L)

        val speeds = tracker.sample(listOf(task("a", pages = 4)), nowMs = 2_000L)

        assertEquals(0.0f, speeds.getValue("a"), 0.001f)
        assertEquals(0.0f, speeds.totalSpeedPagesPerSec(), 0.001f)
    }

    @Test
    fun `reset 后重新开始采样`() {
        val tracker = DownloadSpeedTracker()
        tracker.sample(listOf(task("a", pages = 0)), nowMs = 1_000L)
        tracker.reset()

        assertTrue(tracker.sample(listOf(task("a", pages = 5)), nowMs = 2_000L).isEmpty())
    }

    @Test
    fun `速度文案保留一位小数且不为负`() {
        assertEquals("3.2", formatDownloadSpeed(3.24f))
        assertEquals("0.0", formatDownloadSpeed(-1f))
    }

    private fun task(id: String, pages: Int) = DownloadTask(
        id = id,
        comicId = "comic",
        comicTitle = "标题",
        coverUrl = "",
        episodeId = "ep-$id",
        episodeTitle = "章节",
        episodeOrder = 1,
        downloadedPages = pages,
        createdAt = Instant.fromEpochMilliseconds(0),
        updatedAt = Instant.fromEpochMilliseconds(0),
    )
}
