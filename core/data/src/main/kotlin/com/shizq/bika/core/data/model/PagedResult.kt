package com.shizq.bika.core.data.model

import com.shizq.bika.core.network.model.PageData

/**
 * 分页接口的一页结果。
 *
 * @property totalPages 服务端声明的总页数；不保证与实际数据自洽，见 [nextPageKey]
 */
data class PagedResult<T>(
    val items: List<T>,
    val totalPages: Int,
    val totalCount: Int,
)

/**
 * 单向分页（`prevKey` 恒为 null）的下一页 key。
 *
 * 两个终止条件都必需：`requestedPage >= totalPages` 是正常的末页判断；空页也必须终止——
 * `totalPages` 一旦虚高，只看它的话 Paging 会对着空页一路 append，表现为滚到底一直转圈。
 *
 * 取 [requestedPage] 而不是响应里的页码：服务端对超范围请求会做 clamp，
 * 用被 clamp 回来的值算下一页会原地打转。
 */
fun PagedResult<*>.nextPageKey(requestedPage: Int): Int? = when {
    items.isEmpty() -> null
    requestedPage >= totalPages -> null
    else -> requestedPage + 1
}

internal inline fun <T, R> PageData<T>.toPagedResult(transform: (T) -> R): PagedResult<R> =
    PagedResult(items = docs.map(transform), totalPages = pages, totalCount = total)
