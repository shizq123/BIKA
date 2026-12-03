package com.shizq.bika.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.shizq.bika.core.database.model.ChapterProgressEntity
import com.shizq.bika.core.database.model.ComicLocalStatusRow
import com.shizq.bika.core.database.model.DetailedHistory
import com.shizq.bika.core.database.model.ReadingHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

@Dao
interface ReadingHistoryDao {

    /**
     * 插入或更新一条阅读历史记录。
     * 如果主键已存在，则会替换旧数据。
     * @param history ReadingHistoryEntity 对象
     */
    @Upsert
    suspend fun upsertHistory(history: ReadingHistoryEntity)

    /**
     * 插入或更新多条阅读历史记录。
     * @param histories ReadingHistoryEntity 列表
     */
    @Upsert
    suspend fun upsertHistories(histories: List<ReadingHistoryEntity>)

    /**
     * 删除一条阅读历史记录。
     * 由于在 ChapterProgressEntity 中设置了外键并指定了 onDelete = ForeignKey.CASCADE，
     * 删除 ReadingHistoryEntity 时，所有关联的 ChapterProgressEntity 也会被自动删除。
     * @param history 要删除的 ReadingHistoryEntity 对象
     */
    @Delete
    suspend fun deleteHistory(history: ReadingHistoryEntity)

    /**
     * 根据 ID 删除一条阅读历史记录。
     * @param id 历史记录的 ID
     */
    @Query("DELETE FROM readingHistory WHERE id = :id")
    suspend fun deleteHistoryById(id: String)

    /**
     * 清空所有阅读历史记录。
     * 同样，所有关联的章节进度也会被级联删除。
     */
    @Query("DELETE FROM readingHistory")
    suspend fun clearAllHistories()

    /**
     * 插入或更新一个章节的阅读进度。
     * @param progress ChapterProgressEntity 对象
     */
    @Upsert
    suspend fun upsertChapterProgress(progress: ChapterProgressEntity)

    /**
     * 插入或更新多个章节的阅读进度。
     * @param progressList ChapterProgressEntity 列表
     */
    @Upsert
    suspend fun upsertChapterProgressList(progressList: List<ChapterProgressEntity>)

    /**
     * [核心功能] 获取所有详细的阅读历史记录，并包含它们各自的章节进度列表。
     * 使用 @Transaction 注解可以确保“查询历史记录”和“查询其关联的章节进度”这两个操作是原子性的。
     * 返回一个 Flow，当数据发生变化时，可以自动收到更新。
     * 结果按照最后交互时间降序排列，最新的历史记录会排在最前面。
     *
     * @return 返回一个包含 DetailedHistory 列表的 Flow
     */
    @Transaction
    @Query("SELECT * FROM readingHistory ORDER BY lastInteractionAt DESC")
    fun getDetailedHistories(): Flow<List<DetailedHistory>>

    /**
     * 仅获取最近一条详细阅读历史，无记录时发射 null。
     *
     * 与 [getDetailedHistories] 取首条等价，但把 LIMIT 1 下推到 SQL：
     * 后者会把整张 readingHistory 表连同每行关联的全部 chapterProgress 读出、
     * 建成对象，再丢弃除首条外的所有数据。历史积累到几百条时，
     * Dashboard 冷启和每次历史写入都要付这份代价。
     */
    /**
     * 列表卡片用的轻量本地状态：每本漫画一行，只带收藏标记与读到的最远章节。
     *
     * 列表页（Feed、排行榜）应使用这个查询而不是 [getDetailedHistories]。后者每次
     * 失效都要读出整张 readingHistory 与全部 chapterProgress 并逐行建对象，而阅读器
     * 翻页时每秒写一次进度，回退栈里每个存活的列表页都会跟着重查一遍。
     *
     * 最远章节用关联子查询取 `MAX(chapterId)`：chapterProgress 的主键是
     * `(historyId, chapterId)`，这一步直接走主键索引，不扫表。`chapterId > 0`
     * 排除占位进度，与列表状态的判定口径一致。
     */
    @Query(
        """
        SELECT h.id AS comicId,
               h.isFavourited AS isFavourited,
               h.epsCount AS epsCount,
               p.chapterId AS furthestChapterId,
               p.currentPage AS furthestCurrentPage,
               p.pageCount AS furthestPageCount
        FROM readingHistory AS h
        LEFT JOIN chapterProgress AS p
               ON p.historyId = h.id
              AND p.chapterId = (
                  SELECT MAX(c.chapterId) FROM chapterProgress AS c
                  WHERE c.historyId = h.id AND c.chapterId > 0
              )
        """,
    )
    fun observeComicLocalStatuses(): Flow<List<ComicLocalStatusRow>>

    @Transaction
    @Query("SELECT * FROM readingHistory ORDER BY lastInteractionAt DESC LIMIT 1")
    fun getLatestDetailedHistory(): Flow<DetailedHistory?>

    /**
     * [核心功能] 根据 ID 获取单个详细的阅读历史记录。
     * 同样使用 @Transaction 来保证数据查询的原子性。
     * @param id 历史记录的 ID
     * @return 返回单个 DetailedHistory 对象，可能为 null
     */
    @Transaction
    @Query("SELECT * FROM readingHistory WHERE id = :id")
    suspend fun getDetailedHistoryById(id: String): DetailedHistory?

    @Query("UPDATE readingHistory SET lastInteractionAt = :newTimestamp WHERE id = :id")
    suspend fun updateLastReadAt(id: String, newTimestamp: Instant): Int

    @Query("UPDATE readingHistory SET isFavourited = :isFavourited WHERE id = :id")
    suspend fun updateIsFavourited(id: String, isFavourited: Boolean): Int

    /**
     * 获取某本漫画所有已阅读章节的进度列表，实时 Flow，用于下载列表标记阅读记录。
     * @param comicId 漫画 ID（对应 historyId）
     */
    @Query("SELECT * FROM chapterProgress WHERE historyId = :comicId")
    fun getChapterProgressByComic(comicId: String): Flow<List<ChapterProgressEntity>>

    /**
     * 获取所有漫画所有已阅读章节的进度，供第一层漫画列表显示阅读状态统计。
     * 返回 Flow 实时更新。
     */
    @Query("SELECT * FROM chapterProgress")
    fun getAllChapterProgress(): Flow<List<ChapterProgressEntity>>
}