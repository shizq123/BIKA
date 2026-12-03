package com.shizq.bika.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.shizq.bika.core.data.model.nextPageKey
import com.shizq.bika.core.data.repository.ComicsRepository
import com.shizq.bika.core.model.ComicSummary
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class RecentUpdatesPagingSource @Inject constructor(
    private val comics: ComicsRepository
) : PagingSource<Int, ComicSummary>(), PageInfoReporting {

    override var onPageInfoLoaded: ((totalPages: Int, totalCount: Int) -> Unit)? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, ComicSummary> {
        val page = params.key ?: 1

        return try {
            val result = comics.getRecentComics(page)

            LoadResult.Page<Int, ComicSummary>(
                data = result.items,
                prevKey = null,
                nextKey = result.nextPageKey(page)
            ).also {
                onPageInfoLoaded?.invoke(result.totalPages, result.totalCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, ComicSummary>): Int? =
        state.anchorPosition?.let { position ->
            state.closestPageToPosition(position)?.let { page ->
                page.prevKey?.plus(1) ?: page.nextKey?.minus(1)
            }
        }
}