package com.shizq.bika.core.download.worker

object DownloadWorkSpec {
    const val KEY_TASK_ID = "download_task_id"

    /** 调度模式：区分即时调度 NOW 与延迟唤醒 TICK；缺省表示旧版本遗留的调度请求 */
    const val KEY_DISPATCH_MODE = "download_dispatch_mode"
    const val DISPATCH_MODE_NOW = "now"
    const val DISPATCH_MODE_TICK = "tick"

    const val TAG_CHAPTER_DOWNLOAD = "chapter_download"
    const val TAG_DOWNLOAD_DISPATCH = "download_dispatch"

    /** 旧版本使用的唯一调度名：仅用于升级后把遗留请求转发成一次 NOW */
    const val UNIQUE_DISPATCH_WORK = "download_dispatch"

    /** 即时调度（NOW）的 unique work 名 */
    const val UNIQUE_DISPATCH_NOW_WORK = "download_dispatch_now"

    /** 延迟唤醒（TICK）的 unique work 名 */
    const val UNIQUE_DISPATCH_TICK_WORK = "download_dispatch_tick"

    /** 看门狗阈值：DOWNLOADING 超过该时长无进度更新则视为卡死 */
    const val STALE_TIMEOUT_MS = 5 * 60 * 1000L

    /** 延迟唤醒（TICK）的预约间隔；不是实时保证，只是兜底轮询 */
    const val TICK_DELAY_MS = 60_000L

    fun uniqueTaskWorkName(taskId: String): String =
        "chapter_download:$taskId"
    fun taskTag(taskId: String): String =
        "chapter_download_task:$taskId"
}
