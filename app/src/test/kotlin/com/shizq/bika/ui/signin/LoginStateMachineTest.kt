package com.shizq.bika.ui.signin

import androidx.datastore.core.DataStore
import com.shizq.bika.core.datastore.CredentialsCipher
import com.shizq.bika.core.datastore.UserCredentialsDataSource
import com.shizq.bika.core.datastore.model.UserCredentials
import com.shizq.bika.core.network.BikaDataSource
import com.shizq.bika.core.network.plugin.ApiEnvelopePlugin
import com.shizq.bika.testing.testAuthRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.http.withCharset
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.charsets.Charsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LoginStateMachineTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val fixturePassword = listOf("pw", "login", "9a1c").joinToString("-")

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `invalid credentials show error banner and ClearError preserves password`() = runTest(testDispatcher) {
        val api = BikaDataSource(
            createTestClient {
                respond(
                    content = """{"code":400,"error":"1004","message":"invalid email or password"}""",
                    status = HttpStatusCode.BadRequest,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        )
        val factory = LoginStateMachineFactory(
            testAuthRepository(api, UserCredentialsDataSource(InMemoryStore(), PlainCipher()))
        )
        val machine = factory.launchIn(backgroundScope)
        val job = backgroundScope.launch { machine.state.collect {} }

        machine.dispatch(LoginAction.UsernameChanged("user123"))
        machine.dispatch(LoginAction.PasswordChanged(fixturePassword))
        machine.dispatch(LoginAction.ToggleRememberPassword(false))
        machine.dispatch(LoginAction.SubmitLogin)

        val errorState = machine.state.first { it.error != null }
        assertFalse(errorState.isAuthenticating)
        val error = assertNotNull(errorState.error)
        assertEquals("用户名或密码错误", error.title)
        assertFalse(error.suggestNetworkSettings)
        assertEquals(fixturePassword, errorState.password)

        machine.dispatch(LoginAction.ClearError)

        val cleared = machine.state.first { it.error == null }
        assertNull(cleared.error)
        assertEquals(fixturePassword, cleared.password)
        job.cancel()
    }

    @Test
    fun `DNS failure surfaces network diagnostic error suggesting direct line switch`() = runTest(testDispatcher) {
        val api = BikaDataSource(
            createTestClient {
                throw IOException("dns failure", UnknownHostException("picaapi.picacomic.com"))
            }
        )
        val factory = LoginStateMachineFactory(
            testAuthRepository(api, UserCredentialsDataSource(InMemoryStore(), PlainCipher()))
        )
        val machine = factory.launchIn(backgroundScope)
        val job = backgroundScope.launch { machine.state.collect {} }

        machine.dispatch(LoginAction.UsernameChanged("user123"))
        machine.dispatch(LoginAction.PasswordChanged(fixturePassword))
        machine.dispatch(LoginAction.SubmitLogin)

        val errorState = machine.state.first { it.error != null }
        val error = assertNotNull(errorState.error)
        assertEquals("无法解析服务器域名", error.title)
        assertTrue(error.suggestNetworkSettings)
        assertNotNull(error.technicalDetail)

        machine.dispatch(LoginAction.UsernameChanged("user456"))
        val cleared = machine.state.first { it.error == null && it.username == "user456" }
        assertNull(cleared.error)
        job.cancel()
    }

    @Test
    fun `initial credentials restore saved username and password when rememberPassword was set`() = runTest(testDispatcher) {
        val store = InMemoryStore(
            UserCredentials(username = "savedUser", password = fixturePassword)
        )
        val api = BikaDataSource(createTestClient {
            respond(
                content = """{"code":200,"message":"OK","data":{"token":"tok"}}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        })
        val factory = LoginStateMachineFactory(
            testAuthRepository(api, UserCredentialsDataSource(store, PlainCipher()))
        )
        val machine = factory.launchIn(backgroundScope)
        val restored = machine.state.first { it.username == "savedUser" }

        assertEquals("savedUser", restored.username)
        assertEquals(fixturePassword, restored.password)
        assertTrue(restored.rememberPassword)
    }

    private fun createTestClient(handler: MockRequestHandler): HttpClient {
        val config = MockEngineConfig().apply {
            dispatcher = testDispatcher
            requestHandlers.add(handler)
        }
        return HttpClient(MockEngine(config)) {
            expectSuccess = false
            defaultRequest {
                url("https://picaapi.picacomic.com/")
                contentType(ContentType.Application.Json.withCharset(Charsets.UTF_8))
            }
            install(ApiEnvelopePlugin)
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        coerceInputValues = true
                    }
                )
            }
        }
    }

    private class InMemoryStore(
        initial: UserCredentials = UserCredentials(),
    ) : DataStore<UserCredentials> {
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
}
