package com.shizq.bika.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.shizq.bika.feature.reader.impl.bar.BottomBar
import com.shizq.bika.ui.download.DownloadDetailBottomBar
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class NavigationBarInsetsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `阅读器底部栏按钮在三键导航栏可见时避开导航栏且背景贴底`() {
        assertReaderBottomBarClearsNavBar(navBarVisible = true)
    }

    @Test
    fun `阅读器底部栏在系统栏显隐动画期间仍保持三键导航栏避让`() {
        assertReaderBottomBarClearsNavBar(navBarVisible = false)
    }

    @Test
    fun `下载详情底部阅读按钮不被三键导航栏遮挡`() {
        assertDownloadBottomBarClearsNavBar(
            isSelectMode = false,
            selectedCount = 0,
            expectedButtonTexts = listOf("开始阅读"),
        )
    }

    @Test
    fun `下载详情多选操作按钮不被三键导航栏遮挡`() {
        assertDownloadBottomBarClearsNavBar(
            isSelectMode = true,
            selectedCount = 2,
            expectedButtonTexts = listOf("删除选中 (2)", "打包归档"),
        )
    }

    private fun assertReaderBottomBarClearsNavBar(navBarVisible: Boolean) {
        val navBarHeightPx = with(composeRule.density) { 48.dp.roundToPx() }
        val insets = threeButtonNavInsets(navBarHeightPx, visible = navBarVisible)

        composeRule.setContent {
            MaterialTheme {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("root"),
                    ) {
                        BottomBar(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .testTag("reader:bottomBar"),
                            progressIndicator = { Text("1 / 70") },
                            progressSlider = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(24.dp),
                                )
                            },
                            startActions = {
                                IconButton(
                                    onClick = {},
                                    modifier = Modifier.testTag("reader:menu"),
                                ) {
                                    Text("目录")
                                }
                            },
                            endActions = {
                                IconButton(
                                    onClick = {},
                                    modifier = Modifier.testTag("reader:settings"),
                                ) {
                                    Text("设置")
                                }
                            },
                        )
                    }
                }
            }
        }

        val rootBounds = composeRule.onNodeWithTag("root").fetchSemanticsNode().boundsInRoot
        val barBounds = composeRule.onNodeWithTag("reader:bottomBar").fetchSemanticsNode().boundsInRoot
        val menuBounds = composeRule.onNodeWithTag("reader:menu").fetchSemanticsNode().boundsInRoot
        val settingsBounds = composeRule.onNodeWithTag("reader:settings").fetchSemanticsNode().boundsInRoot

        val navBarTop = rootBounds.bottom - navBarHeightPx
        assertEquals(rootBounds.bottom, barBounds.bottom, absoluteTolerance = 1f)
        assertTrue(
            menuBounds.bottom <= navBarTop + 0.5f,
            "目录按钮底部 ${menuBounds.bottom} 落入三键导航栏顶部 $navBarTop 下方 (visible=$navBarVisible)",
        )
        assertTrue(
            settingsBounds.bottom <= navBarTop + 0.5f,
            "设置按钮底部 ${settingsBounds.bottom} 落入三键导航栏顶部 $navBarTop 下方 (visible=$navBarVisible)",
        )
    }

    private fun assertDownloadBottomBarClearsNavBar(
        isSelectMode: Boolean,
        selectedCount: Int,
        expectedButtonTexts: List<String>,
    ) {
        val navBarHeightPx = with(composeRule.density) { 48.dp.roundToPx() }
        val insets = threeButtonNavInsets(navBarHeightPx, visible = true)

        composeRule.setContent {
            MaterialTheme {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets)) {
                    Scaffold(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("root"),
                        bottomBar = {
                            DownloadDetailBottomBar(
                                isSelectMode = isSelectMode,
                                selectedCount = selectedCount,
                                hasCompletedTask = true,
                                onBatchDeleteClick = {},
                                onBatchExportClick = {},
                                onStartReadClick = {},
                            )
                        },
                    ) { _ -> }
                }
            }
        }

        val rootBounds = composeRule.onNodeWithTag("root").fetchSemanticsNode().boundsInRoot
        val navBarTop = rootBounds.bottom - navBarHeightPx
        for (text in expectedButtonTexts) {
            val buttonBounds = composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
            assertTrue(
                buttonBounds.bottom <= navBarTop + 0.5f,
                "「$text」按钮底部 ${buttonBounds.bottom} 落入三键导航栏顶部 $navBarTop 下方",
            )
        }
    }

    private fun threeButtonNavInsets(heightPx: Int, visible: Boolean): WindowInsetsCompat {
        val navInsets = Insets.of(0, 0, 0, heightPx)
        return WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.navigationBars(),
                if (visible) navInsets else Insets.NONE,
            )
            .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), navInsets)
            .setVisible(WindowInsetsCompat.Type.navigationBars(), visible)
            .build()
    }
}
