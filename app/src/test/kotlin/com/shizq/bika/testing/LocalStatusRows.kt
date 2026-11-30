package com.shizq.bika.testing

import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.data.repository.RoomReadingHistoryRepository
import com.shizq.bika.core.database.dao.ReadingHistoryDao
import com.shizq.bika.core.database.model.ChapterProgressEntity
import com.shizq.bika.core.database.model.ComicLocalStatusRow
import com.shizq.bika.core.database.model.DetailedHistory
import com.shizq.bika.core.database.model.ReadingHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlin.time.Instant

/**
 * 测试用：把假 DAO 里的 [DetailedHistory] 折算成
 * `ReadingHistoryDao.observeComicLocalStatuses` 会返回的行。
 *
 * 口径与那条 SQL 一致（最远章节 = `chapterId > 0` 中序号最大的一条），
 * SQL 本身由 core:database 的 ReadingHistoryDaoTest 对着真实数据库验证。
 */
fun List<DetailedHistory>.toLocalStatusRows(): List<ComicLocalStatusRow> = map { detailed ->
    val furthest = detailed.progressList.filter { it.chapterId > 0 }.maxByOrNull { it.chapterId }
    ComicLocalStatusRow(
        comicId = detailed.history.id,
        isFavourited = detailed.history.isFavourited,
        epsCount = detailed.history.epsCount,
        furthestChapterId = furthest?.chapterId,
        furthestCurrentPage = furthest?.currentPage,
        furthestPageCount = furthest?.pageCount,
    )
}

/**
 * 测试用：历史记录经真实的 [RoomReadingHistoryRepository] 得到的本地状态映射，
 * 与生产路径（DAO 查询行 → 仓储 → 映射）完全一致。
 */
fun List<DetailedHistory>.toLocalStatusMap(): Map<String, ComicLocalStatus> = runBlocking {
    RoomReadingHistoryRepository(StatusRowsDao(toLocalStatusRows())).comicLocalStatuses.first()
}

/** 只支持 [observeComicLocalStatuses] 的 DAO；其余方法在这个辅助里不会被调用。 */
private class StatusRowsDao(private val rows: List<ComicLocalStatusRow>) : ReadingHistoryDao {
    override fun observeComicLocalStatuses(): Flow<List<ComicLocalStatusRow>> = flowOf(rows)

    override fun getDetailedHistories(): Flow<List<DetailedHistory>> = flowOf(emptyList())
    override fun getLatestDetailedHistory(): Flow<DetailedHistory?> = flowOf(null)
    override fun getChapterProgressByComic(comicId: String): Flow<List<ChapterProgressEntity>> =
        flowOf(emptyList())

    override fun getAllChapterProgress(): Flow<List<ChapterProgressEntity>> = flowOf(emptyList())
    override suspend fun getDetailedHistoryById(id: String): DetailedHistory? = null
    override suspend fun upsertHistory(history: ReadingHistoryEntity) = unsupported()
    override suspend fun upsertHistories(histories: List<ReadingHistoryEntity>) = unsupported()
    override suspend fun deleteHistory(history: ReadingHistoryEntity) = unsupported()
    override suspend fun deleteHistoryById(id: String) = unsupported()
    override suspend fun clearAllHistories() = unsupported()
    override suspend fun upsertChapterProgress(progress: ChapterProgressEntity) = unsupported()
    override suspend fun upsertChapterProgressList(progressList: List<ChapterProgressEntity>) = unsupported()
    override suspend fun updateLastReadAt(id: String, newTimestamp: Instant): Int = unsupported()
    override suspend fun updateIsFavourited(id: String, isFavourited: Boolean): Int = unsupported()

    private fun unsupported(): Nothing = error("StatusRowsDao 只用于读取本地状态")
}
