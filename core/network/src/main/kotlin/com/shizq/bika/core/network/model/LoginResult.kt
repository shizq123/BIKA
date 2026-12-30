package com.shizq.bika.core.network.model

import kotlinx.serialization.Serializable

/**
 * 登录结果：成功拿到 token，或被服务端以业务方式拒绝（如账号密码不对）。
 *
 * 网络层/传输层的异常（超时、DNS 失败等）不在此类型内表达，而是照常
 * 从 [com.shizq.bika.core.network.BikaDataSource.login] 抛出，交给调用方
 * 统一的异常处理路径，不要与"表单提交被拒绝"这种业务结果混在一起。
 */
sealed interface LoginResult {
    data class Success(val token: String) : LoginResult
    data class Rejected(
        val reason: String,
        val code: Int? = null,
        val errorCode: String? = null,
    ) : LoginResult
}

/**
 * 注册结果：注册成功或被服务端以业务方式拒绝（如用户名/昵称已存在）。
 *
 * 与 [LoginResult] 一致，网络层/传输层异常以及非 JSON 异常响应照常向上抛出。
 */
sealed interface RegistrationResult {
    data object Success : RegistrationResult
    data class Rejected(
        val message: String,
        val code: Int? = null,
        val errorCode: String? = null,
    ) : RegistrationResult
}

/** `auth/sign-in` 信封 `data` 字段的载荷形状。 */
@Serializable
internal data class LoginTokenPayload(val token: String)

@Serializable
data class SignInData(
    val token: String = "",
    val question1: String = "",
    val question2: String = "",
    val question3: String = "",
    val password: String = ""
)