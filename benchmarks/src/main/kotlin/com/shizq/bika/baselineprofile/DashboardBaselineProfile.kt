package com.shizq.bika.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import com.shizq.bika.PACKAGE_NAME
import com.shizq.bika.dashboard.dashboardScrollFeedDownUp
import com.shizq.bika.dashboard.dashboardWaitForContent
import com.shizq.bika.startActivityAndAllowNotifications
import org.junit.Rule
import org.junit.Test

class DashboardBaselineProfile {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() =
        baselineProfileRule.collect(PACKAGE_NAME) {
            startActivityAndAllowNotifications()

            // 未登录时停在登录页，没有首页可滚：只采集到这里为止的路径，
            // 而不是让 findObject 返回 null 把整次生成搞崩
            if (dashboardWaitForContent()) {
                dashboardScrollFeedDownUp()
            }
        }
}