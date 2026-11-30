package com.shizq.bika.core.logging

import com.shizq.bika.core.common.BikaLog
import org.slf4j.ILoggerFactory
import org.slf4j.IMarkerFactory
import org.slf4j.Logger
import org.slf4j.Marker
import org.slf4j.event.Level
import org.slf4j.helpers.BasicMarkerFactory
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter
import org.slf4j.helpers.NOPMDCAdapter
import org.slf4j.spi.MDCAdapter
import org.slf4j.spi.SLF4JServiceProvider
import java.util.concurrent.ConcurrentHashMap

/**
 * SLF4J 2.x 的后端：把所有日志转发给 [BikaLog]。
 *
 * 取代此前的 Log4j2（约 1500 个类、近 600 KB 字节码，且必须整包 keep）。
 * 这个应用只需要「写 logcat + 追加一个文件」，BikaLog 已经具备，
 * 用不上 Log4j2 的 appender / 插件体系。
 *
 * 由 `META-INF/services/org.slf4j.spi.SLF4JServiceProvider` 登记，SLF4J 在第一次
 * 取 logger 时通过 ServiceLoader 发现它。不依赖 Application 初始化顺序——
 * 顶层 `private val logger = KotlinLogging.logger(...)` 可能早于 `onCreate` 执行。
 */
class BikaSlf4jServiceProvider : SLF4JServiceProvider {
    private val loggerFactory = BikaLoggerFactory()
    private val markerFactory = BasicMarkerFactory()
    private val mdcAdapter = NOPMDCAdapter()

    override fun getLoggerFactory(): ILoggerFactory = loggerFactory

    override fun getMarkerFactory(): IMarkerFactory = markerFactory

    override fun getMDCAdapter(): MDCAdapter = mdcAdapter

    override fun getRequestedApiVersion(): String = REQUESTED_API_VERSION

    override fun initialize() = Unit

    private companion object {
        /** SLF4J 约定：声明兼容 2.0.x 全系列 */
        const val REQUESTED_API_VERSION = "2.0.99"
    }
}

private class BikaLoggerFactory : ILoggerFactory {
    private val loggers = ConcurrentHashMap<String, Logger>()

    override fun getLogger(name: String): Logger = loggers.getOrPut(name) { BikaSlf4jLogger(name) }
}

/**
 * 级别策略：INFO 及以上始终开启；DEBUG/TRACE 只在有去处时开启
 * （debug 包，或用户打开了「本地日志」开关）。是否落盘由 [BikaLog] 按开关决定，
 * ERROR 例外——它无条件落盘，闪退现场不依赖开关。
 */
private class BikaSlf4jLogger(loggerName: String) : LegacyAbstractLogger() {

    init {
        name = loggerName
    }

    override fun isTraceEnabled(): Boolean = LoggingConfigurator.isVerboseEnabled

    override fun isDebugEnabled(): Boolean = LoggingConfigurator.isVerboseEnabled

    override fun isInfoEnabled(): Boolean = true

    override fun isWarnEnabled(): Boolean = true

    override fun isErrorEnabled(): Boolean = true

    override fun getFullyQualifiedCallerName(): String? = null

    override fun handleNormalizedLoggingCall(
        level: Level,
        marker: Marker?,
        messagePattern: String?,
        arguments: Array<out Any?>?,
        throwable: Throwable?,
    ) {
        val message = MessageFormatter.basicArrayFormat(messagePattern, arguments).orEmpty()
        val tag = getName()
        when (level) {
            Level.ERROR -> BikaLog.e(tag, message, throwable)
            Level.WARN -> BikaLog.w(tag, message, throwable)
            Level.INFO -> BikaLog.i(tag, message, throwable)
            Level.DEBUG, Level.TRACE -> BikaLog.d(tag, message, throwable)
        }
    }
}
