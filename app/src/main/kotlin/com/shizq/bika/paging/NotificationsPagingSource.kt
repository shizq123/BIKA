package com.shizq.bika.paging

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.shizq.bika.core.data.model.UserNotification
import com.shizq.bika.core.data.model.nextPageKey
import com.shizq.bika.core.data.repository.UserRepository
import jakarta.inject.Inject
import kotlinx.coroutines.CancellationException

class NotificationsPagingSource @Inject constructor(
    private val userRepository: UserRepository
) : PagingSource<Int, UserNotification>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, UserNotification> {
        val page = params.key ?: 1

        return try {
            val result = userRepository.getNotifications(page)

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

    override fun getRefreshKey(state: PagingState<Int, UserNotification>): Int? = null
}
