package com.shizq.bika.core.network.plugin

import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkExceptionClassifierTest {

    @Test
    fun `nested UnknownHostException inside IOException resolves to DNS_FAILURE`() {
        val wrapped = IOException("failed", UnknownHostException("picaapi.picacomic.com"))
        val classified = classifyNetworkThrowable(wrapped)
        assertEquals(NetworkErrorKind.DNS_FAILURE, classified.kind)
        assertEquals("UnknownHostException", classified.exceptionName)
    }

    @Test
    fun `socket timeout and ktor timeout resolve to TIMEOUT`() {
        assertEquals(
            NetworkErrorKind.TIMEOUT,
            classifyNetworkThrowable(SocketTimeoutException("read timed out")).kind,
        )
        assertEquals(
            NetworkErrorKind.TIMEOUT,
            classifyNetworkThrowable(HttpRequestTimeoutException(HttpRequestBuilder())).kind,
        )
    }

    @Test
    fun `ssl serialization and unauthorized exceptions keep specific kinds`() {
        assertEquals(
            NetworkErrorKind.SSL_ERROR,
            classifyNetworkThrowable(SSLHandshakeException("cert")).kind,
        )
        assertEquals(
            NetworkErrorKind.INVALID_RESPONSE,
            classifyNetworkThrowable(SerializationException("bad json")).kind,
        )
        val unauth = classifyNetworkThrowable(UnauthorizedException("bad cred"))
        assertEquals(NetworkErrorKind.UNAUTHORIZED, unauth.kind)
        assertEquals(401, unauth.code)
    }

    @Test
    fun `ApiException preserves code errorCode and serverMessage`() {
        val api = ApiException(code = 502, serverMessage = "bad gateway", errorCode = "5020")
        val classified = classifyNetworkThrowable(IOException("outer", api))
        assertEquals(NetworkErrorKind.API_ERROR, classified.kind)
        assertEquals(502, classified.code)
        assertEquals("5020", classified.errorCode)
        assertEquals("bad gateway", classified.rawMessage)
    }

    @Test
    fun `plain IOException falls back to NETWORK_UNAVAILABLE`() {
        assertEquals(
            NetworkErrorKind.NETWORK_UNAVAILABLE,
            classifyNetworkThrowable(IOException("connection aborted")).kind,
        )
    }
}
