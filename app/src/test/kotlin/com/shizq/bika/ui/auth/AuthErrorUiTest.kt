package com.shizq.bika.ui.auth

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.shizq.bika.core.data.repository.AuthFailure
import com.shizq.bika.core.data.repository.AuthFailureKind
import com.shizq.bika.ui.signin.LoginAction
import com.shizq.bika.ui.signin.LoginContent
import com.shizq.bika.ui.signin.LoginUiState
import com.shizq.bika.ui.signup.BasicInfoState
import com.shizq.bika.ui.signup.PersonalInfoState
import com.shizq.bika.ui.signup.RegistrationContent
import com.shizq.bika.ui.signup.RegistrationUiState
import com.shizq.bika.ui.signup.SecurityQuestionsState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w400dp-h800dp-xhdpi")
class AuthErrorUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loginContent_displaysErrorBannerWithDnsActionAndDismissesCleanly() {
        var dnsClicks = 0
        val actions = mutableListOf<LoginAction>()
        val errorUi = AuthFailure(
            kind = AuthFailureKind.NETWORK_TIMEOUT,
            rawMessage = "read timed out",
            exceptionName = "SocketTimeoutException",
        ).toUiModel(isLogin = true)

        var state by mutableStateOf(
            LoginUiState(
                username = "user123",
                password = "password123",
                error = errorUi,
            )
        )

        composeRule.setContent {
            MaterialTheme {
                LoginContent(
                    loginState = state,
                    onNavigateToDnsSettings = { dnsClicks++ },
                    dispatch = { action ->
                        actions += action
                        if (action is LoginAction.ClearError) {
                            state = state.copy(error = null)
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("连接服务器超时").assertIsDisplayed()
        composeRule.onNodeWithText("详情：SocketTimeoutException · read timed out").assertIsDisplayed()

        composeRule.onNodeWithText("切换直连线路").performScrollTo().performClick()
        assertEquals(1, dnsClicks)

        composeRule.onNodeWithText("连不上服务器？切换直连线路").performScrollTo().performClick()
        assertEquals(2, dnsClicks)

        composeRule.onNodeWithContentDescription("关闭错误提示").performScrollTo().performClick()
        assertEquals(listOf<LoginAction>(LoginAction.ClearError), actions)
        composeRule.onNodeWithText("连接服务器超时").assertDoesNotExist()
    }

    @Test
    fun registrationContent_showsUsernameHintValidationAndLoadingAndErrorBanner() {
        var uiState by mutableStateOf<RegistrationUiState>(RegistrationUiState.None)
        val basicInfoState = BasicInfoState()
        val securityQuestionsState = SecurityQuestionsState()
        val personalInfoState = PersonalInfoState()
        var dnsClicks = 0
        var clearCalls = 0

        composeRule.setContent {
            MaterialTheme {
                RegistrationContent(
                    registrationUiState = uiState,
                    basicInfoState = basicInfoState,
                    securityQuestionsState = securityQuestionsState,
                    personalInfoState = personalInfoState,
                    onBackClick = {},
                    onCompleterClicked = {},
                    onClearError = {
                        if (uiState is RegistrationUiState.Error) {
                            clearCalls++
                            uiState = RegistrationUiState.None
                        }
                    },
                    onNavigateToDnsSettings = { dnsClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("仅支持英文字母和数字（勿填邮箱）").assertIsDisplayed()

        composeRule.onNodeWithText("昵称").performTextInput("测试昵称")
        composeRule.onNodeWithText("用户名").performTextInput("invalid@mail.com")
        composeRule.onNodeWithText("密码").performTextInput("password123")
        composeRule.onNodeWithText("下一步").performClick()

        composeRule.onAllNodesWithText("用户名只能包含字母和数字").assertCountEquals(2)

        composeRule.onNodeWithText("用户名").performTextReplacement("validUser1")
        composeRule.onNodeWithText("下一步").performClick()

        composeRule.runOnUiThread {
            securityQuestionsState.updateQuestion(0, "Q1")
            securityQuestionsState.updateAnswer(0, "A1")
            securityQuestionsState.updateQuestion(1, "Q2")
            securityQuestionsState.updateAnswer(1, "A2")
            securityQuestionsState.updateQuestion(2, "Q3")
            securityQuestionsState.updateAnswer(2, "A3")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("下一步").performClick()
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            uiState = RegistrationUiState.Loading
            Snapshot.sendApplyNotifications()
        }
        repeat(4) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnUiThread {}
        }
        composeRule.onNodeWithText("注册中...").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText("上一步").assertIsNotEnabled()

        composeRule.runOnUiThread {
            uiState = RegistrationUiState.Error(
                message = "email is already exist",
                failure = AuthFailure(
                    kind = AuthFailureKind.USERNAME_EXISTS,
                    httpOrApiCode = 400,
                    serverErrorCode = "1008",
                    rawMessage = "email is already exist",
                ),
            )
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.onNodeWithText("该用户名已被注册").assertIsDisplayed()
        composeRule.onNodeWithText("请返回「基本信息」更换其他纯字母数字用户名。").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("关闭错误提示").performClick()
        assertEquals(1, clearCalls)
        composeRule.onNodeWithText("该用户名已被注册").assertDoesNotExist()
    }
}
