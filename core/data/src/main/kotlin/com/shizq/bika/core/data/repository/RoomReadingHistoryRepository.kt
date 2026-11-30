package com.shizq.bika.core.data.repository

import com.shizq.bika.core.data.model.ChapterProgress
import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.data.model.DetailedReadingHistory
import com.shizq.bika.core.data.model.asExternalModel
import com.shizq.bika.core.data.model.toLocalStatusMap
import com.shizq.bika.core.database.dao.ReadingHistoryDao
import com.shizq.bika.core.database.model.ChapterProgressEntity
import com.shizq.bika.core.database.model.ReadingHistoryEntity
import jakarta.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

class RoomReadingHistoryRepository @Inject constructor(
    private val historyDao: ReadingHistoryDao,
) : ReadingHistoryRepository {

    override val histories: Flow<List<DetailedReadingHistory>> =
        historyDao.getDetailedHistories().map { list -> list.map { it.asExternalModel() } }

    override val comicLocalStatuses: Flow<Map<String, ComicLocalStatus>> =
        historyDao.observeComicLocalStatuses()
            .map { rows -> rows.toLocalStatusMap() }
            .distinctUntilChanged()

    override val chapterProgressByComic: Flow<Map<String, List<ChapterProgress>>> =
        historyDao.getAllChapterProgress().map { all ->
            all.groupBy(
                keySelector = { it.historyId },
                valueTransform = { it.asExternalModel() },
            )
        }

    override fun observeChapterProgress(comicId: String): Flow<List<ChapterProgress>> =
        historyDao.getChapterProgressByComic(comicId).map { list -> list.map { it.asExternalModel() } }

    override suspend fun getChapterProgress(comicId: String, chapterOrder: Int): ChapterProgress? =
        historyDao.getDetailedHistoryById(comicId)
            ?.progressList
            ?.find { it.chapterId == chapterOrder }
            ?.asExternalModel()

    override suspend fun recordVisit(comicId: String, detail: ComicDetail) {
        historyDao.upsertHistory(
            ReadingHistoryEntity(
                id = comicId,
                title = detail.title,
                author = detail.author,
                coverUrl = detail.cover,
                lastInteractionAt = Clock.System.now(),
                categories = detail.categories,
                pagesCount = detail.pagesCount,
                epsCount = detail.epsCount,
                finished = detail.finished,
                totalLikes = detail.totalLikes,
                isFavourited = detail.isFavourited,
            ),
        )
    }

    override suspend fun setFavourited(comicId: String, isFavourited: Boolean) {
        historyDao.updateIsFavourited(comicId, isFavourited)
    }

    override suspend fun saveChapterProgress(
        comicId: String,
        chapterOrder: Int,
        currentPage: Int,
        pageCount: Int,
        placeholder: suspend () -> HistoryPlaceholder,
    ) {
        val now = Clock.System.now()
        val affectedRows = historyDao.updateLastReadAt(comicId, now)
        if (affectedRows == 0) {
            // 历史条目不存在：章节进度以它为外键，必须先建一条占位记录
            val info = placeholder()
            historyDao.upsertHistory(
                ReadingHistoryEntity(
                    id = comicId,
                    title = info.title,
                    author = UNKNOWN_AUTHOR,
                    coverUrl = info.coverUrl,
                    lastInteractionAt = now,
                ),
            )
        }
        historyDao.upsertChapterProgress(
            ChapterProgressEntity(
                historyId = comicId,
                chapterId = chapterOrder,
                currentPage = currentPage,
                pageCount = pageCount,
                lastReadAt = now,
            ),
        )
    }

    override suspend fun deleteHistory(comicId: String) {
        historyDao.deleteHistoryById(comicId)
    }

    override suspend fun clearHistories() {
        historyDao.clearAllHistories()
    }

    private companion object {
        const val UNKNOWN_AUTHOR = "未知作者"
    }
}
