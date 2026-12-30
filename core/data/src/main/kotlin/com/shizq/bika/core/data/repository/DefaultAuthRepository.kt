package com.shizq.bika.core.data.repository

import com.shizq.bika.core.datastore.UserCredentialsDataSource
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.model.LoginResult
import com.shizq.bika.core.network.model.RegistrationResult
import com.shizq.bika.core.network.auth.SessionManager
import jakarta.inject.Inject
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class DefaultAuthRepository @Inject constructor(
    private val network: BikaDataSource,
    private val credentials: UserCredentialsDataSource,
    private val sessionManager: SessionManager,
) : AuthRepository {

    override val isLoggedIn: Flow<Boolean> =
        credentials.token.map { !it.isNullOrBlank() }

    override suspend fun savedCredentials(): SavedCredentials {
        val stored = credentials.userData.first()
        return SavedCredentials(username = stored.username, password = stored.password)
    }

    override suspend fun currentToken(): String? =
        credentials.currentToken()?.takeIf { it.isNotBlank() }

    override suspend fun login(
        username: String,
        password: String,
        rememberPassword: Boolean,
    ): LoginOutcome = when (val result = network.login(username, password)) {
        is LoginResult.Success -> {
            // 三次写入用 NonCancellable 保护：登录成功后用户往往立刻被导航走，
            // 调用方随之取消。若在 setToken 之后、setUsername 之前被打断，
            // 会留下"已登录但用户名缺失"的半截状态。
            withContext(NonCancellable) {
                credentials.setToken(result.token)
                credentials.setUsername(username)
                credentials.setPassword(if (rememberPassword) password else null)
            }
            // 重置会话终止闸门，使本次会话再次过期时仍能被处理
            sessionManager.onAuthenticated()
            LoginOutcome.Success
        }

        is LoginResult.Rejected -> LoginOutcome.Rejected(
            reason = result.reason,
            code = result.code,
            errorCode = result.errorCode,
        )
    }

    override suspend fun register(form: RegistrationForm): RegistrationOutcome {
        val questions = form.securityQuestions
        val result = network.signUp(
            email = form.username,
            password = form.password,
            name = form.nickname,
            birthday = form.birthday,
            gender = form.gender,
            question1 = questions.getOrNull(0)?.question.orEmpty(),
            answer1 = questions.getOrNull(0)?.answer.orEmpty(),
            question2 = questions.getOrNull(1)?.question.orEmpty(),
            answer2 = questions.getOrNull(1)?.answer.orEmpty(),
            question3 = questions.getOrNull(2)?.question.orEmpty(),
            answer3 = questions.getOrNull(2)?.answer.orEmpty(),
        )
        return when (result) {
            RegistrationResult.Success -> {
                credentials.setUsername(form.username)
                credentials.setPassword(form.password)
                RegistrationOutcome.Success
            }

            is RegistrationResult.Rejected -> RegistrationOutcome.Rejected(
                message = result.message,
                code = result.code,
                errorCode = result.errorCode,
            )
        }
    }

    override suspend fun logout() {
        credentials.setToken(null)
    }
}
