package com.shizq.bika.dashboard

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.shizq.bika.flingElementDownUp

/**
 * 等待首页网格出现。
 *
 * @return 首页是否真的出现了。未登录的设备（全新的 CI 模拟器）会停在登录页，
 *   此时返回 false，调用方不应再去滚动一个不存在的列表。
 */
fun MacrobenchmarkScope.dashboardWaitForContent(): Boolean {
    val gridShown = device.wait(Until.hasObject(By.res("dashboard:grid")), 10_000) == true
    if (gridShown) {
        device.wait(Until.hasObject(By.res("dashboard:channel:Cosplay")), 10_000)
    }
    device.waitForIdle()
    return gridShown
}

fun MacrobenchmarkScope.dashboardScrollFeedDownUp() {
    val feedList = device.findObject(By.res("dashboard:grid"))
    device.flingElementDownUp(feedList)
}