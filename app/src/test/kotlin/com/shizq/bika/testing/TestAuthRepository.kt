package com.shizq.bika.testing

import com.shizq.bika.core.data.repository.AuthRepository
import com.shizq.bika.core.data.repository.DefaultAuthRepository
import com.shizq.bika.core.datastore.UserCredentialsDataSource
import com.shizq.bika.core.message.MessageId
import com.shizq.bika.core.message.MessageReporter
import com.shizq.bika.core.message.UserMessage
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.SessionTokenStore
import com.shizq.bika.core.network.auth.SessionManager

/**
 * 测试用：真实的 [DefaultAuthRepository]，接在调用方提供的网络数据源与凭证存储上。
 *
 * 登录 / 注册的测试关心的是「发出了什么请求、凭证存成了什么」，所以用真实仓储实现，
 * 只把会话管理器需要的两个协作者换成空实现。
 */
fun testAuthRepository(
    api: BikaDataSource,
    credentials: UserCredentialsDataSource,
): AuthRepository = DefaultAuthRepository(
    network = api,
    credentials = credentials,
    sessionManager = SessionManager(NoOpSessionTokenStore, NoOpMessageReporter),
)

private object NoOpSessionTokenStore : SessionTokenStore {
    override suspend fun currentToken(): String? = null
    override suspend fun clearToken() = Unit
}

private object NoOpMessageReporter : MessageReporter {
    override fun report(message: UserMessage): MessageId = message.id
    override fun dismiss(id: MessageId) = Unit
    override fun clear() = Unit
}
