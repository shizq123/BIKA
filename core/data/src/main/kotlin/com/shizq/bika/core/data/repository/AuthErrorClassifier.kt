package com.shizq.bika.core.data.repository

import com.shizq.bika.core.network.plugin.NetworkErrorKind
import com.shizq.bika.core.network.plugin.classifyNetworkThrowable

enum class AuthFailureKind {
    EMPTY_CREDENTIALS,
    INVALID_CREDENTIALS,
    USERNAME_EXISTS,
    NICKNAME_EXISTS,
    RATE_LIMITED,
    SERVER_ERROR,
    VALIDATION_REJECTED,
    NETWORK_DNS,
    NETWORK_TIMEOUT,
    NETWORK_SSL,
    NETWORK_UNAVAILABLE,
    INVALID_RESPONSE,
    UNKNOWN,
}

data class AuthFailure(
    val kind: AuthFailureKind,
    val httpOrApiCode: Int? = null,
    val serverErrorCode: String? = null,
    val rawMessage: String? = null,
    val exceptionName: String? = null,
)

fun classifyRejectedAuth(
    isLogin: Boolean,
    code: Int?,
    errorCode: String?,
    message: String?,
): AuthFailure {
    val normalizedMessage = message?.trim()?.lowercase().orEmpty()
    val normalizedErrorCode = errorCode?.trim().orEmpty()

    val kind = when {
        normalizedErrorCode == "1008" || normalizedMessage == "email is already exist" ->
            AuthFailureKind.USERNAME_EXISTS

        normalizedErrorCode == "1009" || normalizedMessage == "name is already exist" ->
            AuthFailureKind.NICKNAME_EXISTS

        normalizedErrorCode == "1004" ||
            normalizedMessage == "invalid email or password" ||
            (isLogin && code == 401) ->
            AuthFailureKind.INVALID_CREDENTIALS

        code == 429 -> AuthFailureKind.RATE_LIMITED
        code != null && code in 500..599 -> AuthFailureKind.SERVER_ERROR
        else -> AuthFailureKind.VALIDATION_REJECTED
    }

    return AuthFailure(
        kind = kind,
        httpOrApiCode = code,
        serverErrorCode = errorCode,
        rawMessage = message,
    )
}

fun classifyAuthThrowable(
    throwable: Throwable,
    isLogin: Boolean = false,
): AuthFailure {
    val classified = classifyNetworkThrowable(throwable)
    return when (classified.kind) {
        NetworkErrorKind.UNAUTHORIZED -> AuthFailure(
            kind = AuthFailureKind.INVALID_CREDENTIALS,
            httpOrApiCode = classified.code,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.API_ERROR -> classifyRejectedAuth(
            isLogin = isLogin,
            code = classified.code,
            errorCode = classified.errorCode,
            message = classified.rawMessage,
        )

        NetworkErrorKind.DNS_FAILURE -> AuthFailure(
            kind = AuthFailureKind.NETWORK_DNS,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.TIMEOUT -> AuthFailure(
            kind = AuthFailureKind.NETWORK_TIMEOUT,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.SSL_ERROR -> AuthFailure(
            kind = AuthFailureKind.NETWORK_SSL,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.NETWORK_UNAVAILABLE -> AuthFailure(
            kind = AuthFailureKind.NETWORK_UNAVAILABLE,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.INVALID_RESPONSE -> AuthFailure(
            kind = AuthFailureKind.INVALID_RESPONSE,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )

        NetworkErrorKind.UNKNOWN -> AuthFailure(
            kind = AuthFailureKind.UNKNOWN,
            rawMessage = classified.rawMessage,
            exceptionName = classified.exceptionName,
        )
    }
}
