package com.shizq.bika.core.data.model

import com.shizq.bika.core.network.model.NotificationDoc
import com.shizq.bika.core.network.model.Comment as NetworkMyComment

/** 「我的评论」列表里的一条：当前用户发表过的评论，附带所在漫画。 */
data class MyComment(
    val id: String,
    val comicId: String,
    val comicTitle: String,
    val content: String,
    /** 服务端返回的 UTC 时间字符串，未格式化 */
    val createdAt: String,
    val repliesCount: Int,
    val likesCount: Int,
    val isLiked: Boolean,
)

/** 通知列表里的一条。 */
data class UserNotification(
    val id: String,
    val content: String,
    /** 服务端返回的 UTC 时间字符串，未格式化 */
    val createdAt: String,
    val coverUrl: String?,
    /** 点击后跳转的漫画 id；为空表示这条通知不可跳转 */
    val redirectId: String?,
    val isSystem: Boolean,
    val sender: NotificationSender?,
)

data class NotificationSender(
    val name: String,
    val title: String,
    val avatarUrl: String?,
    /** 头像框图片地址 */
    val characterUrl: String?,
)

internal fun NetworkMyComment.toMyComment() = MyComment(
    id = id,
    comicId = comic.id,
    comicTitle = comic.title,
    content = content,
    createdAt = createdAt,
    repliesCount = commentsCount,
    likesCount = likesCount,
    isLiked = isLiked,
)

internal fun NotificationDoc.toUserNotification() = UserNotification(
    id = id,
    content = content,
    createdAt = createdAt,
    coverUrl = cover?.originalImageUrl,
    redirectId = redirectId,
    isSystem = system,
    sender = sender?.let {
        NotificationSender(
            name = it.name,
            title = it.title,
            avatarUrl = it.avatar?.originalImageUrl,
            characterUrl = it.character,
        )
    },
)
