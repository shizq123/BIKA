package com.shizq.bika.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.shizq.bika.core.data.model.MyComment
import com.shizq.bika.core.data.model.nextPageKey
import com.shizq.bika.core.data.repository.UserRepository
import jakarta.inject.Inject
import kotlinx.coroutines.CancellationException

class MineCommentPagingSource @Inject constructor(
    private val userRepository: UserRepository
) : PagingSource<Int, MyComment>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, MyComment> {
        val page = params.key ?: 1

        return try {
            val result = userRepository.getMyComments(page)

            LoadResult.Page(
                data = result.items,
                prevKey = null,
                nextKey = result.nextPageKey(page),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, MyComment>): Int? = null
}