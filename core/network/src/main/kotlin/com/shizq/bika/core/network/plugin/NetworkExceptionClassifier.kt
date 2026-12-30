package com.shizq.bika.core.network.plugin

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class NetworkErrorKind {
    UNAUTHORIZED,
    API_ERROR,
    DNS_FAILURE,
    TIMEOUT,
    SSL_ERROR,
    NETWORK_UNAVAILABLE,
    INVALID_RESPONSE,
    UNKNOWN,
}

data class ClassifiedNetworkError(
    val kind: NetworkErrorKind,
    val code: Int? = null,
    val errorCode: String? = null,
    val rawMessage: String? = null,
    val exceptionName: String? = null,
)

/**
 * 沿异常因果链对网络请求异常进行分类。
 *
 * Ktor / OkHttp 往往会把底层的 [UnknownHostException]、[SocketTimeoutException] 或
 * [SSLException] 包装在更外层的 [IOException] 中，因此按“更具体优先”原则扫描整条因果链。
 */
fun classifyNetworkThrowable(throwable: Throwable): ClassifiedNetworkError {
    val chain = generateSequence(throwable) { it.cause }.take(16).toList()

    chain.firstOrNull { it is UnauthorizedException }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.UNAUTHORIZED,
            code = 401,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    chain.filterIsInstance<ApiException>().firstOrNull()?.let { api ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.API_ERROR,
            code = api.code,
            errorCode = api.errorCode,
            rawMessage = api.serverMessage,
            exceptionName = api::class.simpleName,
        )
    }

    chain.firstOrNull { it is UnknownHostException }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.DNS_FAILURE,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    chain.firstOrNull { it.isTimeoutException() }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.TIMEOUT,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    chain.firstOrNull { it is SSLException }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.SSL_ERROR,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    chain.firstOrNull { it is SerializationException }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.INVALID_RESPONSE,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    chain.firstOrNull { it is IOException }?.let { err ->
        return ClassifiedNetworkError(
            kind = NetworkErrorKind.NETWORK_UNAVAILABLE,
            rawMessage = err.message,
            exceptionName = err::class.simpleName,
        )
    }

    return ClassifiedNetworkError(
        kind = NetworkErrorKind.UNKNOWN,
        rawMessage = throwable.message,
        exceptionName = throwable::class.simpleName,
    )
}

private fun Throwable.isTimeoutException(): Boolean =
    this is SocketTimeoutException ||
        this is HttpRequestTimeoutException ||
        this is ConnectTimeoutException ||
        this is KtorSocketTimeoutException
