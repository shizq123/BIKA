package com.shizq.bika.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.InterProcessCoordinator
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import com.shizq.bika.core.datastore.model.UserCredentials
import jakarta.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * token 每个 API 请求都要读一次，Keystore 解密又是跨进程调用，所以解密结果要缓存；
 * 但缓存一旦给出旧值，后果是带着已登出的 token 发请求，或登录后首个请求不带 token
 * 换来 401、刚建立的会话被终止。这两类问题都不抛异常，只能靠测试钉住。
 *
 * 断言失败时一律不打印凭证取值（见 [assertSecret]）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserCredentialsDataSourceTest {

    private val cipher = CountingCipher()

    // 运行时拼接生成的夹具，不是真实凭证；避免被凭据扫描误判为硬编码口令
    private val tokenA = fixture("token", "a")
    private val tokenB = fixture("token", "b")
    private val username = fixture("user", "name")
    private val password = fixture("pass", "word")

    private val dataStoreScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    @Test
    fun `重复读取token只解密一次且不解密用户名和密码`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA, username = username, password = password))

        repeat(50) { assertSecret(tokenA, dataSource.currentToken(), "第 ${it + 1} 次读取的 token") }

        assertEquals(1, cipher.decryptCount(tokenA), "token 密文未变，只应解密一次")
        assertEquals(0, cipher.decryptCount(username), "读 token 不应解密用户名")
        assertEquals(0, cipher.decryptCount(password), "读 token 不应解密密码")
        assertEquals(1, cipher.totalDecryptCalls, "除 token 的那一次外不应有任何解密调用")
    }

    @Test
    fun `token流随用户名密码变化多次发射时不重复解密token也不解密另外两项`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        val emissions = mutableListOf<String?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            dataSource.token.toList(emissions)
        }

        dataSource.setUsername(username)
        dataSource.setPassword(password)

        assertEquals(3, emissions.size, "初始值加两次存储变化，应发射三次")
        emissions.forEachIndexed { index, value -> assertSecret(tokenA, value, "token 流第 ${index + 1} 次发射") }
        assertEquals(1, cipher.decryptCount(tokenA), "token 密文未变，只应解密一次")
        assertEquals(0, cipher.decryptCount(username), "token 流不应解密用户名")
        assertEquals(0, cipher.decryptCount(password), "token 流不应解密密码")
    }

    @Test
    fun `token流依次发射登录登出后的值`() = runTest {
        val dataSource = dataSourceOver(UserCredentials())
        val emissions = mutableListOf<String?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            dataSource.token.toList(emissions)
        }

        dataSource.setToken(tokenA)
        dataSource.setToken(null)
        dataSource.setToken(tokenB)

        assertEquals(4, emissions.size, "初始值加三次写入，应发射四次")
        assertSecret(null, emissions[0], "未登录时的初始发射")
        assertSecret(tokenA, emissions[1], "登录后的发射")
        assertSecret(null, emissions[2], "登出后的发射")
        assertSecret(tokenB, emissions[3], "再次登录后的发射")
    }

    @Test
    fun `未登录时读到null且不触发任何解密`() = runTest {
        val dataSource = dataSourceOver(sealed(username = username, password = password))

        assertSecret(null, dataSource.currentToken(), "未登录时的 token")
        assertSecret(null, dataSource.token.first(), "未登录时 token 流的首个值")

        assertEquals(0, cipher.totalDecryptCalls, "没有 token 时不应有任何解密调用")
    }

    @Test
    fun `写入token返回后下一次读取就是新值`() = runTest {
        val dataSource = dataSourceOver(UserCredentials())
        assertSecret(null, dataSource.currentToken(), "登录前的 token")

        dataSource.setToken(tokenA)

        assertSecret(tokenA, dataSource.currentToken(), "登录后首次读取的 token")
    }

    @Test
    fun `清除token返回后下一次读取就是null而不是旧token`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        assertSecret(tokenA, dataSource.currentToken(), "登出前的 token")

        dataSource.setToken(null)

        assertSecret(null, dataSource.currentToken(), "登出后首次读取的 token")
        assertSecret(null, dataSource.token.first(), "登出后 token 流的首个值")
    }

    @Test
    fun `换成另一个token后读到新token而不是缓存里的旧token`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        assertSecret(tokenA, dataSource.currentToken(), "切换前的 token")

        dataSource.setToken(tokenB)

        assertSecret(tokenB, dataSource.currentToken(), "切换后首次读取的 token")
        repeat(5) { assertSecret(tokenB, dataSource.currentToken(), "切换后重复读取的 token") }
        assertEquals(1, cipher.decryptCount(tokenA), "旧 token 不应再被解密")
        assertEquals(1, cipher.decryptCount(tokenB), "新 token 只应解密一次")
    }

    /**
     * 清除与重新写入之间故意不做任何读取：明文必须在清除当下就被释放，
     * 不能指望之后恰好有一次读取来顺手清掉。
     */
    @Test
    fun `清除后不经读取再写入相同token会重新解密`() = runTest {
        val dataSource = dataSourceOver(UserCredentials())
        dataSource.setToken(tokenA)
        assertSecret(tokenA, dataSource.currentToken(), "首次登录后的 token")
        assertEquals(1, cipher.decryptCount(tokenA))

        dataSource.setToken(null)
        dataSource.setToken(tokenA)

        assertSecret(tokenA, dataSource.currentToken(), "再次登录后的 token")
        assertEquals(2, cipher.decryptCount(tokenA), "清除时明文应已释放，相同密文也要重新解密")
    }

    /**
     * 上面的用例里第二次 setToken 本身也会让缓存失效，分不清明文是哪一步释放的。
     * 这里清除之后绕过数据源把原密文直接放回存储：缓存若还留着这条密文的明文，
     * 读取会直接命中而不解密。
     */
    @Test
    fun `清除token当下就释放明文而不是等到下一次读写`() = runTest {
        val store = FakeCredentialsStore(sealed(token = tokenA))
        val dataSource = UserCredentialsDataSource(store, cipher)
        assertSecret(tokenA, dataSource.currentToken(), "登出前的 token")
        assertEquals(1, cipher.decryptCount(tokenA))

        dataSource.setToken(null)
        store.replace(sealed(token = tokenA))

        assertSecret(tokenA, dataSource.currentToken(), "原密文放回后读取的 token")
        assertEquals(2, cipher.decryptCount(tokenA), "清除返回时缓存里不应还留着这条密文的明文")
    }

    /** 存储不经 setToken 被清空（如文件损坏后被重置为默认值）时，读到空值也要释放明文。 */
    @Test
    fun `存储被绕过数据源清空后读到null并释放明文`() = runTest {
        val store = FakeCredentialsStore(sealed(token = tokenA))
        val dataSource = UserCredentialsDataSource(store, cipher)
        assertSecret(tokenA, dataSource.currentToken(), "清空前的 token")

        store.replace(UserCredentials())
        assertSecret(null, dataSource.currentToken(), "存储被清空后的 token")
        store.replace(sealed(token = tokenA))

        assertSecret(tokenA, dataSource.currentToken(), "原密文放回后读取的 token")
        assertEquals(2, cipher.decryptCount(tokenA), "读到空值时应已释放明文")
    }

    /**
     * 读取方已经拿到旧快照、正卡在解密里时发生登出：它解出来的明文属于一个已登出的会话，
     * 不能在登出完成之后被存进缓存。登出后特意不做读取，否则读到空值的兜底释放会掩盖问题。
     */
    @Test
    fun `解密途中发生登出时不把已登出token的明文留在缓存里`() = realTime {
        val store = FakeCredentialsStore(sealed(token = tokenA))
        val dataSource = UserCredentialsDataSource(store, cipher)
        val decryptStarted = CompletableDeferred<Unit>()
        val letDecryptFinish = CountDownLatch(1)
        cipher.pauseNextDecrypt {
            decryptStarted.complete(Unit)
            letDecryptFinish.await(20, TimeUnit.SECONDS)
        }

        val inFlightRead = async(Dispatchers.IO) { dataSource.currentToken() }
        decryptStarted.await()
        dataSource.setToken(null)
        letDecryptFinish.countDown()
        assertSecret(tokenA, inFlightRead.await(), "登出前已经开始的读取")
        assertEquals(1, cipher.decryptCount(tokenA))

        store.replace(sealed(token = tokenA))

        assertSecret(tokenA, dataSource.currentToken(), "原密文放回后读取的 token")
        assertEquals(2, cipher.decryptCount(tokenA), "登出期间解出的明文不应被留在缓存里")
    }

    /**
     * 缓存记在实例字段里。若各注入点各持一份实例，登出只会释放发起登出那一份里的明文，
     * 网络层那份要等到它下一次读取才释放，而登出之后未必还有请求。
     */
    @Test
    fun `数据源声明为单例使所有注入点共用同一份缓存`() {
        assertTrue(
            UserCredentialsDataSource::class.java.isAnnotationPresent(Singleton::class.java),
            "UserCredentialsDataSource 必须是 @Singleton",
        )
    }

    @Test
    fun `清除并读到null之后再写入相同token会重新解密`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        assertSecret(tokenA, dataSource.currentToken(), "登出前的 token")

        dataSource.setToken(null)
        assertSecret(null, dataSource.currentToken(), "登出后的 token")
        dataSource.setToken(tokenA)

        assertSecret(tokenA, dataSource.currentToken(), "再次登录后的 token")
        assertEquals(2, cipher.decryptCount(tokenA), "清除时明文应已释放，相同密文也要重新解密")
    }

    @Test
    fun `解密失败不缓存每次读取都重试成功之后才缓存`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        val storedCiphertext = cipher.encrypt(tokenA)

        cipher.keystoreAvailable.set(false)
        assertSecret(storedCiphertext, dataSource.currentToken(), "解密失败时透传的原始值")
        assertSecret(storedCiphertext, dataSource.currentToken(), "再次解密失败时透传的原始值")
        assertEquals(2, cipher.decryptCount(tokenA), "失败不应被记住，每次读取都要重新尝试")

        cipher.keystoreAvailable.set(true)
        assertSecret(tokenA, dataSource.currentToken(), "Keystore 恢复后读取的 token")
        assertEquals(3, cipher.decryptCount(tokenA), "恢复后的首次读取应重新解密")

        repeat(10) { assertSecret(tokenA, dataSource.currentToken(), "解密成功后重复读取的 token") }
        assertEquals(3, cipher.decryptCount(tokenA), "成功的结果应被缓存")
    }

    @Test
    fun `解密成功缓存后Keystore故障不影响已缓存的token`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA))
        assertSecret(tokenA, dataSource.currentToken(), "故障前的 token")

        cipher.keystoreAvailable.set(false)

        assertSecret(tokenA, dataSource.currentToken(), "故障期间读取的 token")
        assertEquals(1, cipher.decryptCount(tokenA))
    }

    @Test
    fun `历史明文token原样返回`() = runTest {
        val legacyToken = fixture("legacy", "token")
        val dataSource = dataSourceOver(UserCredentials(token = legacyToken))

        repeat(3) { assertSecret(legacyToken, dataSource.currentToken(), "历史明文 token") }
        assertSecret(legacyToken, dataSource.token.first(), "token 流给出的历史明文 token")
        assertEquals(0, cipher.totalDecryptCalls, "历史明文没有可解的内容，读 token 不应调用解密")

        assertSecret(legacyToken, dataSource.userData.first().token, "userData 给出的历史明文 token")
    }

    @Test
    fun `userData仍返回三项明文且每次收集都重新解密不留存`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA, username = username, password = password))

        repeat(2) {
            val all = dataSource.userData.first()
            assertSecret(tokenA, all.token, "userData 的 token")
            assertSecret(username, all.username, "userData 的用户名")
            assertSecret(password, all.password, "userData 的密码")
        }

        assertEquals(2, cipher.decryptCount(password), "密码明文不应被留存：两次收集应解密两次")
        assertEquals(2, cipher.decryptCount(username), "用户名明文不应被留存：两次收集应解密两次")

        repeat(5) { assertSecret(tokenA, dataSource.currentToken(), "读过 userData 之后的 token") }
        assertEquals(2, cipher.decryptCount(password), "读 token 不应解密密码")
        assertEquals(2, cipher.decryptCount(username), "读 token 不应解密用户名")
    }

    @Test
    fun `userData在改密和清除密码后立即给出新值`() = runTest {
        val dataSource = dataSourceOver(sealed(token = tokenA, username = username, password = password))
        val newPassword = fixture("pass", "word", "new")

        dataSource.setPassword(newPassword)
        assertSecret(newPassword, dataSource.userData.first().password, "改密后的密码")

        dataSource.setPassword(null)
        val cleared = dataSource.userData.first()
        assertSecret(null, cleared.password, "清除后的密码")
        assertSecret(username, cleared.username, "清除密码后的用户名")
        assertSecret(tokenA, cleared.token, "清除密码后的 token")
    }

    @Test
    fun `并发读取都得到正确token`() = realTime {
        assertConcurrentReadsAreCorrect(
            dataSourceOver(sealed(token = tokenA, username = username, password = password)),
        )
    }

    @Test
    fun `真实DataStore上并发读取都得到正确token`() = realTime {
        val storage = InMemoryStorage(sealed(token = tokenA, username = username, password = password))

        assertConcurrentReadsAreCorrect(UserCredentialsDataSource(realDataStore(storage), cipher))
    }

    /**
     * 写入方只往前推进序号，所以同一个读取方先后读到的序号不可能倒退；
     * 倒退就意味着缓存给出了比存储更旧的 token。
     */
    @Test
    fun `并发读写时同一读取方不会读回更旧的token`() = realTime {
        val lastSequence = 300
        val dataSource = dataSourceOver(sealed(token = sequenceToken(0)))
        val writerDone = AtomicBoolean(false)
        val staleReads = AtomicInteger()
        val unknownReads = AtomicInteger()

        coroutineScope {
            repeat(8) {
                launch(Dispatchers.Default) {
                    var highestSeen = 0
                    while (!writerDone.get()) {
                        val sequence = sequenceOf(dataSource.currentToken())
                        when {
                            sequence == null -> unknownReads.incrementAndGet()
                            sequence < highestSeen -> staleReads.incrementAndGet()
                            else -> highestSeen = sequence
                        }
                        // 假存储读 token 不会挂起：不主动让出的话，读取方会一直占住
                        // Dispatchers.Default 的线程，写入方在只有两个 CPU 的 CI 上永远排不上队
                        yield()
                    }
                }
            }
            launch(Dispatchers.Default) {
                for (sequence in 1..lastSequence) dataSource.setToken(sequenceToken(sequence))
                writerDone.set(true)
            }
        }

        assertEquals(0, staleReads.get(), "读到了比此前更旧的 token")
        assertEquals(0, unknownReads.get(), "读到了从未写入过的值")
        assertEquals(lastSequence, sequenceOf(dataSource.currentToken()), "写入全部完成后应读到最后一个 token")
    }

    /**
     * 真实 DataStore 首次加载要读盘。此时若把「还没加载到」当成「没有 token」返回 null，
     * 冷启动后的首个请求就会不带 token 发出。
     */
    @Test
    fun `存储首次加载完成前读取会等待而不是返回null`() = realTime {
        val storage = InMemoryStorage(sealed(token = tokenA), blockFirstLoad = true)
        val dataSource = UserCredentialsDataSource(realDataStore(storage), cipher)

        val read = async(Dispatchers.Default) { dataSource.currentToken() }
        storage.awaitFirstLoadStarted()
        assertFalse(read.isCompleted, "首次加载尚未完成，读取不应已经返回")

        storage.finishFirstLoad()

        assertSecret(tokenA, read.await(), "加载完成后读到的 token")
    }

    /** 此前的读法是 firstOrNull：Flow 不发射就结束时按未登录返回而不是抛异常，这里保持一致。 */
    @Test
    fun `存储的Flow不发射就结束时读取返回null而不抛异常`() = runTest {
        val emptyStore = object : DataStore<UserCredentials> {
            override val data: Flow<UserCredentials> = emptyFlow()
            override suspend fun updateData(
                transform: suspend (t: UserCredentials) -> UserCredentials,
            ): UserCredentials = error("本用例不写入")
        }

        assertSecret(null, UserCredentialsDataSource(emptyStore, cipher).currentToken(), "Flow 为空时的 token")
    }

    @Test
    fun `存储首次加载完成前token流不发射null`() = realTime {
        val storage = InMemoryStorage(sealed(token = tokenA), blockFirstLoad = true)
        val dataSource = UserCredentialsDataSource(realDataStore(storage), cipher)

        val first = async(Dispatchers.Default) { dataSource.token.first() }
        storage.awaitFirstLoadStarted()
        assertFalse(first.isCompleted, "首次加载尚未完成，token 流不应已经发射")

        storage.finishFirstLoad()

        assertSecret(tokenA, first.await(), "加载完成后 token 流的首个值")
    }

    /**
     * 用真实的 DataStore 实现反复登录/登出，同时有收集方在收 token 流：
     * 收集方拿到的快照可能比存储旧，它不能把旧 token 放回缓存让随后的读取读到。
     */
    @Test
    fun `真实DataStore上反复登录登出时每次写入返回后都立即读到新值`() = realTime {
        val dataSource = UserCredentialsDataSource(realDataStore(InMemoryStorage(UserCredentials())), cipher)
        val collector = launch(Dispatchers.Default) { dataSource.token.collect { } }

        repeat(200) { round ->
            val token = fixture("round", round.toString())
            dataSource.setToken(token)
            assertSecret(token, dataSource.currentToken(), "第 ${round + 1} 轮登录后的 token")
            dataSource.setToken(null)
            assertSecret(null, dataSource.currentToken(), "第 ${round + 1} 轮登出后的 token")
        }

        collector.cancelAndJoin()
    }

    @Test
    fun `真实DataStore上重复读取token只解密一次`() = realTime {
        val storage = InMemoryStorage(sealed(token = tokenA, username = username, password = password))
        val dataSource = UserCredentialsDataSource(realDataStore(storage), cipher)

        repeat(50) { assertSecret(tokenA, dataSource.currentToken(), "第 ${it + 1} 次读取的 token") }

        assertEquals(1, cipher.decryptCount(tokenA), "token 密文未变，只应解密一次")
        assertEquals(1, cipher.totalDecryptCalls, "除 token 的那一次外不应有任何解密调用")
        assertEquals(1, storage.loadCount, "首次加载之后的读取应由 DataStore 的内存状态给出，不再读存储")
    }

    private suspend fun assertConcurrentReadsAreCorrect(dataSource: UserCredentialsDataSource) {
        val readers = 64
        val readsPerReader = 200
        val wrongReads = AtomicInteger()
        val start = CompletableDeferred<Unit>()

        coroutineScope {
            repeat(readers) {
                launch(Dispatchers.Default) {
                    start.await()
                    repeat(readsPerReader) {
                        if (dataSource.currentToken() != tokenA) wrongReads.incrementAndGet()
                    }
                }
            }
            start.complete(Unit)
        }

        assertEquals(0, wrongReads.get(), "并发读取中出现了不正确的 token")
        val decryptsDuringRace = cipher.decryptCount(tokenA)
        // 竞争下允许重复解密，但每个读取方至多一次：落败者下一次读取必然命中缓存
        assertTrue(decryptsDuringRace in 1..readers, "并发读取期间解密了 $decryptsDuringRace 次，超出 1..$readers")
        assertEquals(0, cipher.decryptCount(username), "并发读 token 不应解密用户名")
        assertEquals(0, cipher.decryptCount(password), "并发读 token 不应解密密码")

        repeat(10) { assertSecret(tokenA, dataSource.currentToken(), "竞争结束后读取的 token") }
        assertEquals(decryptsDuringRace, cipher.decryptCount(tokenA), "竞争结束后结果应已缓存，不再解密")
    }

    private fun dataSourceOver(initial: UserCredentials) =
        UserCredentialsDataSource(FakeCredentialsStore(initial), cipher)

    private fun realDataStore(storage: InMemoryStorage): DataStore<UserCredentials> =
        DataStoreFactory.create(storage = storage, scope = dataStoreScope)

    /** 以密文形式落在存储里的初始凭证，等价于此前某次运行写入的结果。 */
    private fun sealed(
        token: String? = null,
        username: String? = null,
        password: String? = null,
    ) = UserCredentials(
        token = token?.let(cipher::encrypt),
        username = username?.let(cipher::encrypt),
        password = password?.let(cipher::encrypt),
    )

    private fun sequenceToken(sequence: Int): String = fixture("sequence", sequence.toString())

    private fun sequenceOf(token: String?): Int? =
        token?.removePrefix(fixture("sequence", ""))?.toIntOrNull()
}

private fun fixture(vararg parts: String): String = (listOf("fixture") + parts).joinToString("-")

/**
 * 比较凭证取值。失败信息只说明是哪一项不符，不带期望值与实际值：
 * 断言输出会原样进入构建日志，凭证类的值不应出现在那里，夹具也不例外。
 */
private fun assertSecret(expected: String?, actual: String?, what: String) {
    assertTrue(expected == actual, "$what 与预期不符（不打印凭证取值）")
}

/**
 * 这些用例要在真实线程上竞争或等待真实 DataStore，虚拟时间在这里没有意义；
 * 超时用来让「永远等不到」的失败尽快暴露，而不是卡住整个构建。
 */
private fun realTime(block: suspend CoroutineScope.() -> Unit) = runBlocking {
    withTimeout(30_000) { block() }
}

/**
 * 可逆、确定性的假密码器：相同明文总是得到相同密文，
 * 这样「清除后重新写入同一 token」会再次出现同一密文，才能看出缓存有没有真的清掉。
 * 密文是明文反转后加前缀，把密文当明文返回的错误会被取值断言抓到。
 */
private class CountingCipher : CredentialsCipher() {
    /** 置为 false 模拟 Keystore 瞬时故障：密文格式正确但解不出来。 */
    val keystoreAvailable = AtomicBoolean(true)

    private val decryptCalls = ConcurrentHashMap<String, AtomicInteger>()
    private val pendingPause = AtomicReference<(() -> Unit)?>(null)

    val totalDecryptCalls: Int get() = decryptCalls.values.sumOf { it.get() }

    /** 让下一次解密在返回前先执行 [pause]（只生效一次），用来把读取方停在解密中途。 */
    fun pauseNextDecrypt(pause: () -> Unit) {
        pendingPause.set(pause)
    }

    /** [plain] 对应的密文被送去解密的次数，成功与失败都算。 */
    fun decryptCount(plain: String): Int = decryptCalls[encrypt(plain)]?.get() ?: 0

    override fun encrypt(plain: String): String = PREFIX + plain.reversed()

    override fun isEncrypted(value: String): Boolean = value.startsWith(PREFIX)

    override fun decrypt(value: String): String? {
        // 先计数再判断前缀：对历史明文的调用也要算进总数
        decryptCalls.computeIfAbsent(value) { AtomicInteger() }.incrementAndGet()
        if (!value.startsWith(PREFIX)) return null
        pendingPause.getAndSet(null)?.invoke()
        if (!keystoreAvailable.get()) return null
        return value.removePrefix(PREFIX).reversed()
    }

    private companion object {
        const val PREFIX = "enc:"
    }
}

private class FakeCredentialsStore(initial: UserCredentials) : DataStore<UserCredentials> {
    private val state = MutableStateFlow(initial)
    private val writeLock = Mutex()

    override val data: Flow<UserCredentials> = state

    /** 绕过数据源直接改写存储内容，模拟不经 setToken 发生的变化。 */
    fun replace(snapshot: UserCredentials) {
        state.value = snapshot
    }

    override suspend fun updateData(
        transform: suspend (t: UserCredentials) -> UserCredentials,
    ): UserCredentials = writeLock.withLock {
        transform(state.value).also { state.value = it }
    }
}

/**
 * 给真实 DataStore 实现用的内存存储：读写不落盘，但加载时机、内存快照、
 * 写入与读取之间的先后关系都由 DataStore 自己的实现决定，与线上一致。
 *
 * @param blockFirstLoad 为 true 时首次加载会停住，直到 [finishFirstLoad]
 */
private class InMemoryStorage(
    initial: UserCredentials,
    blockFirstLoad: Boolean = false,
) : Storage<UserCredentials> {
    private val persisted = AtomicReference(initial)
    private val loads = AtomicInteger()
    private val firstLoadStarted = CompletableDeferred<Unit>()
    private val firstLoadGate = CompletableDeferred<Unit>().apply { if (!blockFirstLoad) complete(Unit) }

    val loadCount: Int get() = loads.get()

    suspend fun awaitFirstLoadStarted() = firstLoadStarted.await()

    fun finishFirstLoad() {
        firstLoadGate.complete(Unit)
    }

    override fun createConnection(): StorageConnection<UserCredentials> = Connection()

    private inner class Connection : StorageConnection<UserCredentials> {
        override val coordinator: InterProcessCoordinator = createSingleProcessCoordinator("in-memory-credentials")

        override suspend fun <R> readScope(
            block: suspend ReadScope<UserCredentials>.(locked: Boolean) -> R,
        ): R = Scope().block(true)

        override suspend fun writeScope(block: suspend WriteScope<UserCredentials>.() -> Unit) = Scope().block()

        override fun close() = Unit
    }

    private inner class Scope : WriteScope<UserCredentials> {
        override suspend fun readData(): UserCredentials {
            loads.incrementAndGet()
            firstLoadStarted.complete(Unit)
            firstLoadGate.await()
            return persisted.get()
        }

        override suspend fun writeData(value: UserCredentials) {
            persisted.set(value)
        }

        override fun close() = Unit
    }
}
