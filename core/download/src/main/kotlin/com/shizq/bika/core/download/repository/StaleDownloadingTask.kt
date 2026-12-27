package com.shizq.bika.core.download.repository

/**
 * 一条超时/卡死的 DOWNLOADING 任务，带上它被认领时写入的 `worker_token`
 * （即认领它的那个章节 WorkRequest 的 UUID），供上层按 token 精确取消旧 Work，
 * 避免按章节名误取消用户重置后启动的新一代 Work。
 */
data class StaleDownloadingTask(
    val taskId: String,
    val workerToken: String?,
)
