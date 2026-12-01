package com.shizq.bika.core.common

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 日志文件的唯一写入者，同时负责日志文件管理（clearLogs/getLogFile 等）。
 *
 * 业务代码统一用 KotlinLogging（见各模块 logger 定义）；它经 SLF4J 落到
 * `:core:logging` 的 provider，最终转发到这里。因此「本地日志」开关
 * （[init] 的 enabled）对所有日志生效：关闭时只有 ERROR 落盘，其余只进 logcat。
 */
object BikaLog {

    /** 单个日志文件的上限；超过后轮转为 [PREVIOUS_LOG_FILE_NAME]，只保留一份历史。 */
    internal const val MAX_LOG_FILE_BYTES = 2L * 1024 * 1024
    internal const val PREVIOUS_LOG_FILE_NAME = "app-prev.log"

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var isLoggingEnabled: Boolean = false

    /** 「本地日志」开关是否打开；关闭时 DEBUG/INFO/WARN 不落盘。 */
    val isFileLoggingEnabled: Boolean get() = isLoggingEnabled

    private val lock = Any()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    /**
     * 常驻的日志输出流，避免每写一行都 open/close 一次文件。
     *
     * 开启「本地日志」后日志会在业务线程（往往是主线程）上写，原来
     * `File.appendText` 每行都要打开、定位、关闭文件并 stat 一次大小；
     * 复用同一个流后每行只剩一次 write + flush。轮转和清空时需要先关流
     * （否则截断后流位置还停在旧偏移，会写出空洞文件）。
     */
    private var outputStream: FileOutputStream? = null

    /** 当前文件已写入的字节数，用来替代每行一次的 [File.length] 系统调用。 */
    private var writtenBytes: Long = 0

    fun init(context: Context, enabled: Boolean) {
        synchronized(lock) {
            isLoggingEnabled = enabled
            val logsDir = File(context.applicationContext.filesDir, "logs")
            if (!logsDir.exists()) {
                logsDir.mkdirs()
            }
            val file = File(logsDir, "app.log")
            if (!file.exists()) {
                try {
                    file.createNewFile()
                } catch (e: Exception) {
                    try {
                        Log.e("BikaLog", "Failed to create log file: ${file.absolutePath}", e)
                    } catch (_: Exception) {}
                }
            }
            logFile = file
            // 只登记文件，不常驻打开：默认（关闭本地日志）的用户不该多占一个 fd。
            // 但要先把已有大小记账，轮转判断才不会漏掉历史内容。
            closeStreamLocked()
            writtenBytes = file.length()
        }
    }

    fun d(tag: String, message: String, throwable: Throwable? = null) {
        try {
            Log.d(tag, message, throwable)
        } catch (_: Exception) {}
        if (isLoggingEnabled) {
            writeLog("DEBUG", tag, message, throwable)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        try {
            Log.e(tag, message, throwable)
        } catch (_: Exception) {}
        writeLogSync("ERROR", tag, message, throwable)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        try {
            Log.w(tag, message, throwable)
        } catch (_: Exception) {}
        if (isLoggingEnabled) {
            writeLog("WARN", tag, message, throwable)
        }
    }

    fun i(tag: String, message: String, throwable: Throwable? = null) {
        try {
            Log.i(tag, message, throwable)
        } catch (_: Exception) {}
        if (isLoggingEnabled) {
            writeLog("INFO", tag, message, throwable)
        }
    }

    private fun writeLog(level: String, tag: String, message: String, throwable: Throwable? = null) {
        writeLogSync(level, tag, message, throwable)
    }

    /**
     * 同步写入日志文件（崩溃路径专用，保证进程死亡前落盘）。
     * 崩溃日志无条件写入：用户最需要日志的正是闪退场景，不依赖日志开关。
     */
    private fun writeLogSync(level: String, tag: String, message: String, throwable: Throwable? = null) {
        val targetFile = logFile ?: return
        synchronized(lock) {
            try {
                rotateIfOversized(targetFile)
                val timeStr = dateFormat.format(Date())
                val logLine = buildString {
                    append(timeStr).append(" [").append(level).append("] [").append(tag).append("]: ").append(message).append("\n")
                    if (throwable != null) {
                        val stack = try {
                            Log.getStackTraceString(throwable)
                        } catch (_: Exception) {
                            ""
                        }
                        if (stack.isNotBlank()) {
                            append(stack).append("\n")
                        } else {
                            append(throwable.stackTraceToString()).append("\n")
                        }
                    }
                }
                val bytes = logLine.toByteArray(Charsets.UTF_8)
                val stream = ensureStreamLocked(targetFile) ?: run {
                    // 拿不到常驻流时退化成一次性追加，至少不丢这行日志
                    targetFile.appendText(logLine)
                    return
                }
                stream.write(bytes)
                stream.flush()
                writtenBytes += bytes.size
            } catch (e: Exception) {
                closeStreamLocked()
                try {
                    Log.e("BikaLog", "Failed to write log", e)
                } catch (_: Exception) {}
            }
        }
    }

    /** 打开（或复用）追加流；调用方必须持有 [lock]。 */
    private fun openStreamLocked(file: File): FileOutputStream? {
        closeStreamLocked()
        return try {
            val stream = FileOutputStream(file, true)
            outputStream = stream
            writtenBytes = file.length()
            stream
        } catch (e: Exception) {
            try {
                Log.e("BikaLog", "Failed to open log stream", e)
            } catch (_: Exception) {}
            null
        }
    }

    /**
     * 返回可用的追加流；文件被外部删除（清理工具、用户手动删）时重新打开，
     * 否则继续往已 unlink 的 inode 里写，日志会静默丢失。
     * 调用方必须持有 [lock]。
     */
    private fun ensureStreamLocked(file: File): FileOutputStream? {
        val current = outputStream
        if (current != null && file.exists()) return current
        return openStreamLocked(file)
    }

    /** 关闭常驻流；调用方必须持有 [lock]。`writtenBytes` 只反映磁盘文件大小，不随流关闭复位。 */
    private fun closeStreamLocked() {
        try {
            outputStream?.flush()
            outputStream?.close()
        } catch (_: Exception) {}
        outputStream = null
    }

    /**
     * 文件超过 [MAX_LOG_FILE_BYTES] 时轮转：当前文件改名为历史文件（覆盖上一份），
     * 之后的写入会新建 app.log。没有这一步，开着日志开关的设备上文件会无界增长。
     * 调用方必须持有 [lock]。
     */
    private fun rotateIfOversized(targetFile: File) {
        if (writtenBytes <= MAX_LOG_FILE_BYTES) return
        // 先关流：Windows / 部分设备不允许改名正被打开的文件，也避免旧偏移写入新文件
        closeStreamLocked()
        val previous = File(targetFile.parentFile, PREVIOUS_LOG_FILE_NAME)
        previous.delete()
        if (!targetFile.renameTo(previous)) {
            // 改名失败（极少见）时退化为截断，宁可丢历史也不能让文件继续涨
            FileOutputStream(targetFile, false).close()
        }
        // 流保持关闭：紧接着的写入会由 ensureStreamLocked 重新打开新文件
    }

    fun getLogFile(): File? {
        return logFile
    }

    fun clearLogs() {
        synchronized(lock) {
            try {
                closeStreamLocked()
                val currentFile = logFile
                if (currentFile != null && currentFile.exists()) {
                    FileOutputStream(currentFile, false).close()
                }
                currentFile?.parentFile?.listFiles()?.forEach { file ->
                    if (file != currentFile && file.name.startsWith("app") && file.name.endsWith(".log")) {
                        file.delete()
                    }
                }
                // 不在这里预开流：下一次真正落盘时 ensureStreamLocked 会打开
                writtenBytes = currentFile?.length() ?: 0
            } catch (e: Exception) {
                try {
                    Log.e("BikaLog", "Failed to clear logs", e)
                } catch (_: Exception) {}
            }
        }
    }
}
