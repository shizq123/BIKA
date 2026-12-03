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
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 请求签名、登录态判断这两条高频路径只需要 token。它们若绕回「解密全部凭证」的读法，
 * 功能上看不出任何区别，只是每个请求多出三次 Keystore 调用、密码明文也被无谓地解出来，
 * 所以用解密次数钉住它们走的是哪条路。
 *
 * 断言失败时一律不打印凭证取值（见 [assertSecret]）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthTokenReadPathTest {

    private val cipher = CountingCipher()

    // 运行时拼接生成的夹具，不是真实凭证；避免被凭据扫描误判为硬编码口令
    private val token = fixture("token")
    private val username = fixture("user", "name")
    private val password = fixture("pass", "word")

    private fun credentialsOver(initial: UserCredentials) =
        UserCredentialsDataSource(InMemoryCredentialsStore(initial), cipher)

    private fun sealed(
        token: String? = null,
        username: String? = null,
        password: String? = null,
    ) = UserCredentials(
        token = token?.let(cipher::encrypt),
        username = username?.let(cipher::encrypt),
        password = password?.let(cipher::encrypt),
    )

    private fun authRepository(
        credentials: UserCredentialsDataSource,
        loginResponse: String = "{}",
    ): DefaultAuthRepository {
        val engine = MockEngine {
            respond(loginResponse, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = HttpClient(engine) {
            defaultRequest {
                url("https://api.invalid/")
                contentType(ContentType.Application.Json)
            }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; coerceInputValues = true })
            }
        }
        return DefaultAuthRepository(
            network = BikaDataSource(client),
            credentials = credentials,
            sessionManager = SessionManager(DataStoreSessionTokenStore(credentials), NoOpMessageReporter),
        )
    }

    @Test
    fun `请求签名反复读token只解密一次且不解密用户名和密码`() = runTest {
        val tokenStore = DataStoreSessionTokenStore(
            credentialsOver(sealed(token = token, username = username, password = password)),
        )

        repeat(30) { assertSecret(token, tokenStore.currentToken(), "第 ${it + 1} 个请求读到的 token") }

        assertEquals(1, cipher.decryptCount(token), "token 密文未变，只应解密一次")
        assertEquals(0, cipher.decryptCount(username), "请求签名不应解密用户名")
        assertEquals(0, cipher.decryptCount(password), "请求签名不应解密密码")
    }

    @Test
    fun `仓储读token和登录态不解密用户名和密码`() = runTest {
        val repository = authRepository(
            credentialsOver(sealed(token = token, username = username, password = password)),
        )

        repeat(10) {
            assertSecret(token, repository.currentToken(), "仓储给出的 token")
            assertTrue(repository.isLoggedIn.first(), "存有 token 时应为已登录")
        }

        assertEquals(1, cipher.decryptCount(token), "token 密文未变，只应解密一次")
        assertEquals(0, cipher.decryptCount(username), "读 token 与登录态不应解密用户名")
        assertEquals(0, cipher.decryptCount(password), "读 token 与登录态不应解密密码")
    }

    /**
     * 登录成功后调用方立刻会发出带鉴权的请求。若此时读到的还是 null，请求会不带 token
     * 发出并换来 401，会话终止逻辑随即把刚写入的 token 清掉。
     */
    @Test
    fun `登录返回后请求签名立即读到新token`() = runTest {
        val credentials = credentialsOver(UserCredentials())
        val tokenStore = DataStoreSessionTokenStore(credentials)
        val repository = authRepository(credentials, loginResponse = """{"token":"$token"}""")
        assertSecret(null, tokenStore.currentToken(), "登录前请求签名读到的 token")

        val outcome = repository.login(username, password, rememberPassword = true)

        assertEquals(LoginOutcome.Success, outcome)
        assertSecret(token, tokenStore.currentToken(), "登录后首个请求读到的 token")
        assertSecret(token, repository.currentToken(), "登录后仓储给出的 token")
        assertTrue(repository.isLoggedIn.first(), "登录后应为已登录")
    }

    @Test
    fun `登出返回后请求签名立即读到null`() = runTest {
        val credentials = credentialsOver(sealed(token = token, username = username, password = password))
        val tokenStore = DataStoreSessionTokenStore(credentials)
        val repository = authRepository(credentials)
        assertSecret(token, tokenStore.currentToken(), "登出前请求签名读到的 token")

        repository.logout()

        assertSecret(null, tokenStore.currentToken(), "登出后首个请求读到的 token")
        assertSecret(null, repository.currentToken(), "登出后仓储给出的 token")
        assertFalse(repository.isLoggedIn.first(), "登出后应为未登录")
    }

    @Test
    fun `会话被终止清除token后仓储立即读到null`() = runTest {
        val credentials = credentialsOver(sealed(token = token))
        val tokenStore = DataStoreSessionTokenStore(credentials)
        val repository = authRepository(credentials)
        assertSecret(token, repository.currentToken(), "会话终止前的 token")

        tokenStore.clearToken()

        assertSecret(null, repository.currentToken(), "会话终止后仓储给出的 token")
        assertSecret(null, tokenStore.currentToken(), "会话终止后请求签名读到的 token")
    }

    @Test
    fun `登录态随登录登出依次变化`() = runTest {
        val credentials = credentialsOver(UserCredentials())
        val repository = authRepository(credentials)
        val states = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            repository.isLoggedIn.toList(states)
        }

        credentials.setToken(token)
        credentials.setToken(null)

        assertEquals(listOf(false, true, false), states)
    }

    /** 空白 token 是历史数据里出现过的形态：仓储把它当未登录，请求签名则原样交给网络层。 */
    @Test
    fun `空白token在仓储里视为未登录而请求签名原样返回`() = runTest {
        val blank = "  "
        val credentials = credentialsOver(UserCredentials(token = blank))
        val repository = authRepository(credentials)

        assertSecret(null, repository.currentToken(), "仓储对空白 token 的返回")
        assertFalse(repository.isLoggedIn.first(), "空白 token 应视为未登录")
        assertSecret(blank, DataStoreSessionTokenStore(credentials).currentToken(), "请求签名对空白 token 的返回")
    }

    @Test
    fun `登录页预填仍能取到用户名和密码明文`() = runTest {
        val repository = authRepository(
            credentialsOver(sealed(token = token, username = username, password = password)),
        )

        val saved = repository.savedCredentials()

        assertSecret(username, saved.username, "预填的用户名")
        assertSecret(password, saved.password, "预填的密码")
    }
}

private fun fixture(vararg parts: String): String = (listOf("fixture") + parts).joinToString("-")

/**
 * 比较凭证取值。失败信息只说明是哪一项不符，不带期望值与实际值：
 * 断言输出会原样进入构建日志，凭证类的值不应出现在那里，夹具也不例外。
 */
private fun assertSecret(expected: String?, actual: String?, what: String) {
    assertTrue(expected == actual, "$what 与预期不符（不打印凭证取值）")
}

/** 可逆、确定性的假密码器，按密文统计解密次数。 */
private class CountingCipher : CredentialsCipher() {
    private val decryptCalls = ConcurrentHashMap<String, AtomicInteger>()

    /** [plain] 对应的密文被送去解密的次数。 */
    fun decryptCount(plain: String): Int = decryptCalls[encrypt(plain)]?.get() ?: 0

    override fun encrypt(plain: String): String = PREFIX + plain.reversed()

    override fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    override fun decrypt(value: String): String? {
        if (!value.startsWith(PREFIX)) return null
        decryptCalls.computeIfAbsent(value) { AtomicInteger() }.incrementAndGet()
        return value.removePrefix(PREFIX).reversed()
    }

    private companion object {
        const val PREFIX = "enc:"
    }
}

private class InMemoryCredentialsStore(initial: UserCredentials) : DataStore<UserCredentials> {
    private val state = MutableStateFlow(initial)

    override val data: Flow<UserCredentials> = state

    override suspend fun updateData(
        transform: suspend (t: UserCredentials) -> UserCredentials,
    ): UserCredentials = transform(state.value).also { state.value = it }
}

private object NoOpMessageReporter : MessageReporter {
    override fun report(message: UserMessage): MessageId = message.id
    override fun dismiss(id: MessageId) = Unit
    override fun clear() = Unit
}
