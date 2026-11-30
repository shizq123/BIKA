package com.shizq.bika.core.database.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shizq.bika.core.database.BikaDatabase
import com.shizq.bika.core.database.model.ChapterProgressEntity
import com.shizq.bika.core.database.model.ComicLocalStatusRow
import com.shizq.bika.core.database.model.ReadingHistoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * [ReadingHistoryDao.observeComicLocalStatuses] 对着真实 SQLite 的回归测试。
 *
 * 这条查询替代了列表页对 `getDetailedHistories` 的全表订阅。它的口径
 * （最远章节 = `chapterId > 0` 中序号最大的一条）必须与列表状态的判定一致，
 * 否则卡片上的「有更新 / 已读完」标签会悄悄算错。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReadingHistoryDaoTest {

    private lateinit var db: BikaDatabase
    private lateinit var dao: ReadingHistoryDao

    private val now = Instant.fromEpochMilliseconds(1_000L)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            BikaDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = db.readingHistoryDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `每本漫画一行且取序号最大的章节而非最近阅读的章节`() = runTest {
        dao.upsertHistory(history("a", epsCount = 5, isFavourited = true))
        dao.upsertChapterProgressList(
            listOf(
                progress("a", chapterId = 1, currentPage = 2, pageCount = 20, at = 9_000L),
                progress("a", chapterId = 3, currentPage = 18, pageCount = 20, at = 1_000L),
                progress("a", chapterId = 2, currentPage = 7, pageCount = 30, at = 5_000L),
            ),
        )

        val rows = dao.observeComicLocalStatuses().first()

        assertEquals(
            listOf(
                ComicLocalStatusRow(
                    comicId = "a",
                    isFavourited = true,
                    epsCount = 5,
                    furthestChapterId = 3,
                    furthestCurrentPage = 18,
                    furthestPageCount = 20,
                ),
            ),
            rows,
        )
        assertTrue(rows.single().furthestChapterCompleted)
    }

    @Test
    fun `没有章节进度的历史记录仍返回一行且最远章节为空`() = runTest {
        // 只打开过详情页：收藏状态仍要能注入，但不该显示阅读状态
        dao.upsertHistory(history("a", epsCount = 3, isFavourited = true))

        val row = dao.observeComicLocalStatuses().first().single()

        assertTrue(row.isFavourited)
        assertNull(row.furthestChapterId)
        assertNull(row.furthestCurrentPage)
        assertNull(row.furthestPageCount)
        assertFalse(row.furthestChapterCompleted)
    }

    @Test
    fun `占位章节进度不算作最远章节`() = runTest {
        dao.upsertHistory(history("only-placeholder"))
        dao.upsertChapterProgress(progress("only-placeholder", chapterId = 0, currentPage = 5, pageCount = 20))
        dao.upsertHistory(history("mixed"))
        dao.upsertChapterProgressList(
            listOf(
                progress("mixed", chapterId = 0, currentPage = 19, pageCount = 20),
                progress("mixed", chapterId = 2, currentPage = 1, pageCount = 20),
            ),
        )

        val rows = dao.observeComicLocalStatuses().first().associateBy { it.comicId }

        assertNull(rows.getValue("only-placeholder").furthestChapterId)
        assertEquals(2, rows.getValue("mixed").furthestChapterId)
        assertEquals(1, rows.getValue("mixed").furthestCurrentPage)
    }

    @Test
    fun `多本漫画互不串数据`() = runTest {
        dao.upsertHistories(listOf(history("a", epsCount = 2), history("b", epsCount = 9)))
        dao.upsertChapterProgressList(
            listOf(
                progress("a", chapterId = 2, currentPage = 20, pageCount = 20),
                progress("b", chapterId = 7, currentPage = 1, pageCount = 40),
                progress("b", chapterId = 4, currentPage = 40, pageCount = 40),
            ),
        )

        val rows = dao.observeComicLocalStatuses().first().associateBy { it.comicId }

        assertEquals(2, rows.size)
        assertEquals(2, rows.getValue("a").furthestChapterId)
        assertTrue(rows.getValue("a").furthestChapterCompleted)
        assertEquals(7, rows.getValue("b").furthestChapterId)
        assertFalse(rows.getValue("b").furthestChapterCompleted)
    }

    @Test
    fun `删除历史记录后对应行消失`() = runTest {
        dao.upsertHistories(listOf(history("a"), history("b")))
        dao.upsertChapterProgress(progress("a", chapterId = 1, currentPage = 1, pageCount = 10))

        dao.deleteHistoryById("a")

        assertEquals(listOf("b"), dao.observeComicLocalStatuses().first().map { it.comicId })
    }

    private fun history(
        id: String,
        epsCount: Int = 1,
        isFavourited: Boolean = false,
    ) = ReadingHistoryEntity(
        id = id,
        title = "Comic $id",
        author = "Author",
        coverUrl = "",
        lastInteractionAt = now,
        epsCount = epsCount,
        isFavourited = isFavourited,
    )

    private fun progress(
        historyId: String,
        chapterId: Int,
        currentPage: Int,
        pageCount: Int,
        at: Long = 1_000L,
    ) = ChapterProgressEntity(
        historyId = historyId,
        chapterId = chapterId,
        currentPage = currentPage,
        pageCount = pageCount,
        lastReadAt = Instant.fromEpochMilliseconds(at),
    )
}
