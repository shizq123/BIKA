package com.shizq.bika.feature.comicdetail.impl

import com.shizq.bika.core.data.model.ChapterProgress
import com.shizq.bika.core.data.model.isCompleted

/** 阅读状态与作品是否完结独立；重读较早章节不应降低已到达的章节。 */
enum class ComicReadingStatus {
    HasUpdates,
    Completed,
    Read,
}

internal fun resolveComicReadingStatus(
    episodeCount: Int,
    progress: List<ChapterProgress>,
): ComicReadingStatus? {
    val furthest = progress.filter { it.chapterNumber > 0 }.maxByOrNull { it.chapterNumber }
        ?: return null
    return when {
        episodeCount <= 0 -> ComicReadingStatus.Read
        furthest.chapterNumber < episodeCount -> ComicReadingStatus.HasUpdates
        furthest.chapterNumber == episodeCount && furthest.isCompleted -> ComicReadingStatus.Completed
        else -> ComicReadingStatus.Read
    }
}
