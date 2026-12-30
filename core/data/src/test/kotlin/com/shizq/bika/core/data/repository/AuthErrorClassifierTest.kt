package com.shizq.bika.core.data.repository

import androidx.datastore.core.DataStore
import com.shizq.bika.core.data.network.DataStoreSessionTokenStore
import com.shizq.bika.core.datastore.CredentialsCipher
import com.shizq.bika.core.datastore.UserCredentialsDataSource
import com.shizq.bika.core.datastore.model.UserCredentials
import com.shizq.bika.core.message.MessageId
import com.shizq.bika.core.message.MessageReporter
import com.shizq.bika.core.message.UserMessage
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.auth.SessionManager
import com.shizq.bika.core.network.plugin.ApiEnvelopePlugin
import com.shizq.bika.core.network.plugin.ApiException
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class AuthErrorClassifierTest {

    @Test
    fun `classifyRejectedAuth maps known codes and messages accurately`() {
        assertEquals(
            AuthFailureKind.INVALID_CREDENTIALS,
            classifyRejectedAuth(isLogin = true, code = 400, errorCode = "1004", message = "invalid email or password").kind,
        )
        assertEquals(
            AuthFailureKind.INVALID_CREDENTIALS,
            classifyRejectedAuth(isLogin = true, code = 401, errorCode = null, message = "unauthorized").kind,
        )
        assertEquals(
            AuthFailureKind.USERNAME_EXISTS,
            classifyRejectedAuth(isLogin = false, code = 400, errorCode = "1008", message = "email is already exist").kind,
        )
        assertEquals(
            AuthFailureKind.NICKNAME_EXISTS,
            classifyRejectedAuth(isLogin = false, code = 400, errorCode = "1009", message = "name is already exist").kind,
        )
        assertEquals(
            AuthFailureKind.RATE_LIMITED,
            classifyRejectedAuth(isLogin = true, code = 429, errorCode = null, message = "too many requests").kind,
        )
        assertEquals(
            AuthFailureKind.SERVER_ERROR,
            classifyRejectedAuth(isLogin = false, code = 502, errorCode = null, message = "bad gateway").kind,
        )
        val validation = classifyRejectedAuth(isLogin = false, code = 400, errorCode = "1000", message = "accept header is required")
        assertEquals(AuthFailureKind.VALIDATION_REJECTED, validation.kind)
        assertEquals("1000", validation.serverErrorCode)
    }

    @Test
    fun `classifyAuthThrowable maps transport and HTTP throwables cleanly`() {
        assertEquals(
            AuthFailureKind.NETWORK_DNS,
            classifyAuthThrowable(IOException("dns", UnknownHostException("api.test")), isLogin = true).kind,
        )
        assertEquals(
            AuthFailureKind.NETWORK_TIMEOUT,
            classifyAuthThrowable(SocketTimeoutException("timeout"), isLogin = false).kind,
        )
        assertEquals(
            AuthFailureKind.NETWORK_SSL,
            classifyAuthThrowable(SSLHandshakeException("ssl"), isLogin = true).kind,
        )
        assertEquals(
            AuthFailureKind.RATE_LIMITED,
            classifyAuthThrowable(ApiException(429, "rate limited"), isLogin = true).kind,
        )
    }

    @Test
    fun `DefaultAuthRepository surfaces USERNAME_EXISTS on registration rejection and rethrows DNS errors on login`() = runTest {
        val repo = repository {
            respond(
                content = """{"code":400,"error":"1008","message":"email is already exist"}""",
                status = HttpStatusCode.BadRequest,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val outcome = repo.register(
            RegistrationForm(
                username = "user123",
                password = "password123",
                nickname = "nick",
                birthday = "2000-01-01",
                gender = "m",
                securityQuestions = List(3) { SecurityAnswer("q$it", "a$it") },
            )
        )
        assertIs<RegistrationOutcome.Rejected>(outcome)
        assertEquals(AuthFailureKind.USERNAME_EXISTS, outcome.failure.kind)
        assertEquals("1008", outcome.errorCode)

        val dnsRepo = repository {
            throw UnknownHostException("picaapi.picacomic.com")
        }
        assertFailsWith<UnknownHostException> {
            dnsRepo.login("user123", "password123", rememberPassword = false)
        }
    }

    private fun repository(handler: MockRequestHandler): DefaultAuthRepository {
        val credentials = UserCredentialsDataSource(
            InMemoryStore(UserCredentials()),
            PlainCipher(),
        )
        val client = HttpClient(MockEngine(handler)) {
            expectSuccess = false
            defaultRequest {
                url("https://api.invalid/")
                contentType(ContentType.Application.Json)
            }
            install(ApiEnvelopePlugin)
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; coerceInputValues = true })
            }
        }
        return DefaultAuthRepository(
            network = BikaDataSource(client),
            credentials = credentials,
            sessionManager = SessionManager(DataStoreSessionTokenStore(credentials), NoOpReporter),
        )
    }

    private class InMemoryStore(initial: UserCredentials) : DataStore<UserCredentials> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<UserCredentials> = state
        override suspend fun updateData(transform: suspend (UserCredentials) -> UserCredentials): UserCredentials =
            transform(state.value).also { state.value = it }
    }

    private class PlainCipher : CredentialsCipher() {
        override fun encrypt(plain: String): String = plain
        override fun decrypt(value: String): String = value
        override fun isEncrypted(value: String): Boolean = false
    }

    private object NoOpReporter : MessageReporter {
        override fun report(message: UserMessage): MessageId = message.id
        override fun dismiss(id: MessageId) = Unit
        override fun clear() = Unit
    }
}
