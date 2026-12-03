package com.shizq.bika.core.logging

import android.content.Context
import android.content.ContextWrapper
import com.shizq.bika.core.common.BikaLog
import io.github.oshai.kotlinlogging.KotlinLogging
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.slf4j.LoggerFactory
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 整条日志链路：KotlinLogging → SLF4J → [BikaSlf4jServiceProvider] → [BikaLog] 文件。
 *
 * 核心契约是「本地日志」开关必须真的管住文件输出。旧的 Log4j2 后端绕过了开关，
 * 关着开关也照样把全部级别写进 app.log。
 */
class BikaSlf4jLoggingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesDir: File
    private lateinit var context: Context
    private lateinit var logFile: File

    private class TestContext(private val filesDirFile: File) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = filesDirFile
    }

    @Before
    fun setup() {
        filesDir = tempFolder.newFolder("files")
        context = TestContext(filesDir)
        BikaLog.init(context, false)
        logFile = BikaLog.getLogFile()!!
        LoggingConfigurator.configureLogging(logFile.parentFile!!, verboseLogcat = false)
    }

    @Test
    fun `SLF4J 通过 ServiceLoader 发现本项目的 provider`() {
        // 没发现 provider 时 SLF4J 会静默退化成 NOP logger，所有日志凭空消失
        val factory = LoggerFactory.getILoggerFactory()
        assertEquals("BikaLoggerFactory", factory.javaClass.simpleName)
    }

    @Test
    fun `开关关闭时只有 ERROR 落盘`() {
        val logger = KotlinLogging.logger("SwitchOff")

        logger.debug { "debug-off" }
        logger.info { "info-off" }
        logger.warn { "warn-off" }
        logger.error { "error-off" }

        val content = logFile.readText()
        assertFalse("debug-off" in content)
        assertFalse("info-off" in content)
        assertFalse("warn-off" in content)
        assertTrue("error-off" in content, "ERROR 无条件落盘：闪退现场不依赖开关")
    }

    @Test
    fun `开关打开后全部级别落盘且带 logger 名与异常栈`() {
        BikaLog.init(context, true)
        val logger = KotlinLogging.logger("SwitchOn")

        logger.debug { "debug-on" }
        logger.info { "info-on" }
        logger.warn(IllegalStateException("warn-cause")) { "warn-on" }

        val content = logFile.readText()
        assertTrue("[DEBUG] [SwitchOn]: debug-on" in content)
        assertTrue("[INFO] [SwitchOn]: info-on" in content)
        assertTrue("[WARN] [SwitchOn]: warn-on" in content)
        assertTrue("warn-cause" in content)
    }

    @Test
    fun `开关关闭且非 debug 包时 DEBUG 的消息 lambda 不被求值`() {
        val logger = KotlinLogging.logger("Lazy")
        var evaluated = false

        logger.debug {
            evaluated = true
            "expensive"
        }
        assertFalse(evaluated, "没有去处的 DEBUG 不该付出拼字符串的代价")

        LoggingConfigurator.configureLogging(logFile.parentFile!!, verboseLogcat = true)
        logger.debug {
            evaluated = true
            "expensive"
        }
        assertTrue(evaluated)
    }

    @Test
    fun `SLF4J 占位符格式照常工作`() {
        // Ktor 等第三方库直接用 SLF4J 的 {} 占位符，不经过 KotlinLogging
        LoggerFactory.getLogger("Placeholder").error("code={} host={}", 401, "example")

        assertTrue("[ERROR] [Placeholder]: code=401 host=example" in logFile.readText())
    }

    @Test
    fun `启动时清掉旧版 Log4j2 的按天归档但保留其他文件`() {
        val logsDir = logFile.parentFile!!
        val legacy = File(logsDir, "app-2026-10-14.log").apply { writeText("old") }
        val previous = File(logsDir, "app-prev.log").apply { writeText("prev") }
        val unrelated = File(logsDir, "notes.txt").apply { writeText("keep") }

        LoggingConfigurator.configureLogging(logsDir, verboseLogcat = false)

        assertFalse(legacy.exists())
        assertTrue(previous.exists(), "当前轮转机制的历史文件不属于遗留归档")
        assertTrue(unrelated.exists())
        assertTrue(logFile.exists())
    }
}
