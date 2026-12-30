package com.shizq.bika.core.data.repository

import kotlinx.coroutines.flow.Flow

/**
 * 登录态与本地凭证的唯一入口。
 *
 * 登录、注册、登出此前分散在各个 ViewModel / 状态机里，各自直接读写凭证存储并调用网络数据源。
 */
interface AuthRepository {
    /** 当前是否已登录（本地存有 token）。 */
    val isLoggedIn: Flow<Boolean>

    /** 上次保存的用户名与密码，供登录页预填。 */
    suspend fun savedCredentials(): SavedCredentials

    /** 当前登录 token；未登录时为 null。 */
    suspend fun currentToken(): String?

    /**
     * 登录。成功时保存 token 与用户名，并按 [rememberPassword] 保存或清除密码。
     *
     * 账号密码不对等业务拒绝以 [LoginOutcome.Rejected] 返回；
     * 超时、无网络等传输层异常照常抛出，由调用方统一处理。
     */
    suspend fun login(username: String, password: String, rememberPassword: Boolean): LoginOutcome

    /**
     * 注册。成功时保存用户名与密码，供随后的登录页预填。
     *
     * 服务端拒绝（如账号已存在）以 [RegistrationOutcome.Rejected] 返回；
     * 传输层异常与响应格式异常照常抛出。
     */
    suspend fun register(form: RegistrationForm): RegistrationOutcome

    /** 登出：只清 token，保留用户名与密码，使登录页仍能预填。 */
    suspend fun logout()
}

data class SavedCredentials(
    val username: String?,
    val password: String?,
)

sealed interface LoginOutcome {
    data object Success : LoginOutcome

    /** @property reason 服务端给出的拒绝原因（原文，未本地化） */
    data class Rejected(
        val reason: String,
        val code: Int? = null,
        val errorCode: String? = null,
        val failure: AuthFailure = classifyRejectedAuth(
            isLogin = true,
            code = code,
            errorCode = errorCode,
            message = reason,
        ),
    ) : LoginOutcome
}

sealed interface RegistrationOutcome {
    data object Success : RegistrationOutcome

    /** @property message 服务端给出的失败说明 */
    data class Rejected(
        val message: String,
        val code: Int? = null,
        val errorCode: String? = null,
        val failure: AuthFailure = classifyRejectedAuth(
            isLogin = false,
            code = code,
            errorCode = errorCode,
            message = message,
        ),
    ) : RegistrationOutcome
}

/**
 * 注册表单。
 *
 * @property username 登录用的账号（服务端字段名是 email，但实际就是用户名）
 * @property securityQuestions 密保问题；服务端要求恰好 3 组，不足的部分按空字符串提交
 */
data class RegistrationForm(
    val username: String,
    val password: String,
    val nickname: String,
    val birthday: String,
    val gender: String,
    val securityQuestions: List<SecurityAnswer>,
)

data class SecurityAnswer(
    val question: String,
    val answer: String,
)
