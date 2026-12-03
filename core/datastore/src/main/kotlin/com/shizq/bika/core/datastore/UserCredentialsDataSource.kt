package com.shizq.bika.core.datastore

import androidx.datastore.core.DataStore
import com.shizq.bika.core.datastore.model.UserCredentials
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicReference

private val logger = KotlinLogging.logger("Credentials")

/**
 * 凭证的加密存取。
 *
 * 必须是单例：token 的解密结果记在实例字段里，若每个注入点各持一份实例，
 * 登出只会让发起登出的那份失效，其余实例里的 token 明文会一直留到它们下一次读取，
 * 而登出之后往往不再有下一次读取。
 */
@Singleton
open class UserCredentialsDataSource @Inject constructor(
    private val userCredentials: DataStore<UserCredentials>,
    private val credentialsCipher: CredentialsCipher,
) {
    /**
     * token 的解密结果，以密文为键。
     *
     * 每个 API 请求都要读 token，而 Keystore 解密是一次跨进程调用，不能每次都做。
     * 这里只记「解密」这一步，存储快照仍然每次现读（首次加载后由 DataStore 从内存给出），
     * 因为登录/登出返回后的下一次读取必须立刻看到新值：若改成由存储的 Flow 异步喂给
     * 一个常驻缓存，登录成功后的首个请求可能读到 null 而不带 token 发出，被服务端判 401，
     * 刚建立的会话随即被终止；登出后的请求则可能仍带着旧 token。
     *
     * 只存 token：用户名与密码的明文不进入任何常驻字段。
     *
     * 每次失效都换成一个新的空实例而不是复用同一个：读取方靠「存入时缓存是否还是
     * 读快照之前看到的那个实例」判断期间有没有发生过写入，见 [currentToken]。
     */
    private val tokenMemo = AtomicReference(TokenMemo())

    /**
     * 对外暴露解密后的明文凭证；历史明文数据自动透传（解密返回 null 时原样使用）。
     *
     * 每次收集都会解密全部三项且不留存结果，只用于登录页预填、改密这类低频场景；
     * 只需要 token 时用 [currentToken] 或 [token]。
     */
    open val userData: Flow<UserCredentials> = userCredentials.data.map { it.decrypt(credentialsCipher) }

    /**
     * 明文 token；未登录时为 null。存储每次变化都会发射。
     *
     * 发射过来的快照在收集方被调度到时可能已经过期，拿它去填缓存会把已登出的
     * token 明文放回去，所以每次发射都重新现读，不使用发射值本身。
     */
    open val token: Flow<String?> = userCredentials.data.map { currentToken() }

    /**
     * 当前明文 token；未登录时为 null。
     *
     * 存储尚未完成首次加载时会挂起等待，而不是返回 null：调用方会把 null 当作
     * 「未登录」，请求不带 token 发出后换来的 401 会终止一个本来有效的会话。
     */
    open suspend fun currentToken(): String? {
        // 必须先取缓存再读快照：这样读快照之后发生的任何一次 setToken 都会让下面的 compareAndSet 失败
        val seen = tokenMemo.get()
        // 加载未完成时这里是挂起而不是 null；firstOrNull 只在 Flow 不发射就结束时给出 null，按未登录处理
        val stored = userCredentials.data.firstOrNull()?.token
        if (stored == null) {
            // setToken 被调用方取消时，写入可能在它的失效动作之后才真正落盘，
            // 其间的读取会把旧明文重新放进缓存；读到空值时再释放一次兜底
            if (seen.stored != null) tokenMemo.compareAndSet(seen, TokenMemo())
            return null
        }
        if (stored == seen.stored) return seen.plain
        // 历史明文没有可解的东西，原样返回；它本来就以明文躺在存储快照里，无需再留一份
        if (!credentialsCipher.isEncrypted(stored)) return stored

        val plain = credentialsCipher.decrypt(stored)
        if (plain == null) {
            // 失败不入缓存：Keystore 的瞬时故障若被记住，会在整个进程存活期内一直生效
            logIfDecryptFailed(stored, "token")
            return stored
        }
        // 用 compareAndSet 而不是直接 set：本次读到的快照若在解密期间已被登出覆盖，
        // 直接写入会把已登出的 token 明文留在内存里。
        // 并发读取中落败的一方只是没存进去，至多多解密一次，返回值不受影响。
        tokenMemo.compareAndSet(seen, TokenMemo(stored, plain))
        return plain
    }

    open suspend fun setToken(token: String?) {
        try {
            userCredentials.updateData {
                it.copy(token = token?.encrypt(credentialsCipher))
            }
        } finally {
            // 落盘之后再失效：登出时明文立即释放，不依赖之后还有没有读取。
            // 写入失败或被取消时同样失效：此时无法确定存储里是哪个值，宁可多解密一次。
            tokenMemo.set(TokenMemo())
        }
    }

    open suspend fun setUsername(username: String?) {
        userCredentials.updateData {
            it.copy(username = username?.encrypt(credentialsCipher))
        }
    }

    open suspend fun setPassword(password: String?) {
        userCredentials.updateData {
            it.copy(password = password?.encrypt(credentialsCipher))
        }
    }

    private fun String.encrypt(cipher: CredentialsCipher): String = cipher.encrypt(this)

    private fun UserCredentials.decrypt(cipher: CredentialsCipher): UserCredentials = copy(
        token = token?.let { decryptWithLog(it, "token", cipher) },
        username = username?.let { decryptWithLog(it, "username", cipher) },
        password = password?.let { decryptWithLog(it, "password", cipher) },
    )

    /**
     * 解密凭证；历史明文（无 enc: 前缀）原样透传；
     * 密文解密失败（Keystore 密钥随备份恢复丢失、数据损坏）时记录告警，
     * 避免用户遇到"token 乱串导致登录失败"却无从排查。
     */
    private fun decryptWithLog(value: String, name: String, cipher: CredentialsCipher): String {
        val plain = cipher.decrypt(value)
        if (plain == null) logIfDecryptFailed(value, name)
        return plain ?: value
    }

    /** 只记录是哪一项凭证，不记录它的值：密文与明文都不能进日志。 */
    private fun logIfDecryptFailed(value: String, name: String) {
        if (credentialsCipher.isEncrypted(value)) {
            logger.error { "凭证 $name 解密失败（密钥丢失或数据损坏），将原样透传；建议重新登录" }
        }
    }

    /** 密文与明文成对出现且不可变，读取方不会看到「新密文配旧明文」。 */
    private class TokenMemo(val stored: String? = null, val plain: String? = null)
}
