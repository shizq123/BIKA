package com.shizq.bika.core.logging

import com.shizq.bika.core.common.BikaLog
import java.io.File

/**
 * 日志后端的进程级配置。
 *
 * 日志链路：KotlinLogging → SLF4J → [BikaSlf4jServiceProvider] → [BikaLog]
 * （logcat + `files/logs/app.log`）。SLF4J 通过 ServiceLoader 自行发现 provider，
 * 不需要在这里注册；这里只负责两件与进程相关的事。
 */
object LoggingConfigurator {

    /** 旧版 Log4j2 按天滚动出来的归档文件名，形如 `app-2026-10-14.log`。 */
    private val legacyDailyArchive = Regex("""app-\d{4}-\d{2}-\d{2}\.log""")

    /**
     * 是否无条件输出 DEBUG/TRACE 到 logcat（debug 包为 true）。
     * release 包里为 false，此时只有用户打开「本地日志」开关才会产生 DEBUG 日志。
     */
    @Volatile
    var verboseLogcat: Boolean = false
        private set

    /** DEBUG/TRACE 当前是否有去处；为 false 时调用方的日志 lambda 不会被求值。 */
    internal val isVerboseEnabled: Boolean
        get() = verboseLogcat || BikaLog.isFileLoggingEnabled

    /**
     * @param logsFolder 日志目录，与 [BikaLog] 使用的是同一个
     * @param verboseLogcat 见 [LoggingConfigurator.verboseLogcat]
     */
    fun configureLogging(logsFolder: File, verboseLogcat: Boolean) {
        this.verboseLogcat = verboseLogcat
        deleteLegacyArchives(logsFolder)
    }

    /**
     * 清掉旧版 Log4j2 留下的按天归档。
     *
     * 那套配置每天滚动出一个文件且从不删除（`DefaultRolloverStrategy.max` 只约束
     * `%i` 计数器，不约束日期模式），老用户的设备上会一直累积。现在没有任何代码
     * 再读写这些文件——查看/导出只认 app.log——留着只是占空间。
     */
    private fun deleteLegacyArchives(logsFolder: File) {
        runCatching {
            logsFolder.listFiles()
                ?.filter { it.isFile && legacyDailyArchive.matches(it.name) }
                ?.forEach { it.delete() }
        }
    }
}
