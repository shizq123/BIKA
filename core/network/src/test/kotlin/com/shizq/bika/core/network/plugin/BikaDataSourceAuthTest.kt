package com.shizq.bika.core.network.plugin

import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.model.LoginResult
import com.shizq.bika.core.network.model.RegistrationResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class BikaDataSourceAuthTest {

    @Test
    fun `login propagates transport exceptions instead of swallowing them`() = runTest {
        val cases = listOf(
            UnknownHostException("picaapi.picacomic.com"),
            SocketTimeoutException("connect timed out"),
            IOException("connection reset by peer"),
        )
        for (failure in cases) {
            client(installEnvelopePlugin = true) {
                throw failure
            }.use { http ->
                assertFailsWith<IOException> {
                    BikaDataSource(http).login("user123", "secret123")
                }
            }
        }
    }

    @Test
    fun `login preserves server code and errorCode on ApiException rejection`() = runTest {
        client(installEnvelopePlugin = true) {
            respond(
                content = """{"code":400,"error":"1004","message":"invalid email or password"}""",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }.use { http ->
            val result = BikaDataSource(http).login("user@example.com", "wrong")
            assertEquals(
                LoginResult.Rejected(
                    reason = "invalid email or password",
                    code = 400,
                    errorCode = "1004",
                ),
                result,
            )
        }
    }

    @Test
    fun `signUp extracts code errorCode and message on HTTP 400 JSON error`() = runTest {
        client(installEnvelopePlugin = false) {
            respond(
                content = """{"code":400,"error":"1008","message":"email is already exist"}""",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }.use { http ->
            val result = BikaDataSource(http).signUp(
                email = "user123",
                password = "password123",
                name = "nick",
                birthday = "2000-01-01",
                gender = "m",
                answer1 = "a1",
                answer2 = "a2",
                answer3 = "a3",
                question1 = "q1",
                question2 = "q2",
                question3 = "q3",
            )
            assertEquals(
                RegistrationResult.Rejected(
                    message = "email is already exist",
                    code = 400,
                    errorCode = "1008",
                ),
                result,
            )
        }
    }

    @Test
    fun `signUp wraps HTTP 502 HTML response into ApiException instead of raw SerializationException`() = runTest {
        client(installEnvelopePlugin = false) {
            respond(
                content = "<html><body>502 Bad Gateway</body></html>",
                status = HttpStatusCode.BadGateway,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
            )
        }.use { http ->
            val error = assertFailsWith<ApiException> {
                BikaDataSource(http).signUp(
                    email = "user123",
                    password = "password123",
                    name = "nick",
                    birthday = "2000-01-01",
                    gender = "m",
                    answer1 = "a1",
                    answer2 = "a2",
                    answer3 = "a3",
                    question1 = "q1",
                    question2 = "q2",
                    question3 = "q3",
                )
            }
            assertEquals(502, error.code)
            assertEquals("请求失败（HTTP 502）", error.serverMessage)
        }
    }

    @Test
    fun `signUp returns Success when server responds 200`() = runTest {
        client(installEnvelopePlugin = false) {
            respond(
                content = """{"code":200,"message":"success"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }.use { http ->
            val result = BikaDataSource(http).signUp(
                email = "user123",
                password = "password123",
                name = "nick",
                birthday = "2000-01-01",
                gender = "m",
                answer1 = "a1",
                answer2 = "a2",
                answer3 = "a3",
                question1 = "q1",
                question2 = "q2",
                question3 = "q3",
            )
            assertIs<RegistrationResult.Success>(result)
        }
    }

    private fun client(
        installEnvelopePlugin: Boolean,
        handler: MockRequestHandler,
    ): HttpClient = HttpClient(MockEngine(handler)) {
        expectSuccess = false
        defaultRequest {
            url("https://example.test/")
            contentType(ContentType.Application.Json)
        }
        if (installEnvelopePlugin) {
            install(ApiEnvelopePlugin)
        }
        install(ContentNegotiation) { json() }
    }
}
