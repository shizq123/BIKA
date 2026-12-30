package com.shizq.bika.ui.signup

import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shizq.bika.core.data.repository.classifyRejectedAuth
import com.shizq.bika.core.ui.wizard.Wizard
import com.shizq.bika.core.ui.wizard.WizardStep
import com.shizq.bika.ui.auth.AuthErrorBanner
import com.shizq.bika.ui.auth.toUiModel

@Composable
fun RegistrationScreen(
    viewModel: RegistrationViewModel = hiltViewModel(),
    onBackClick: () -> Unit,
    onNavigateToDnsSettings: () -> Unit = {},
) {
    val registrationUiState by viewModel.registrationState.collectAsStateWithLifecycle()

    RegistrationContent(
        registrationUiState = registrationUiState,
        basicInfoState = viewModel.basicInfoState,
        securityQuestionsState = viewModel.securityQuestionsState,
        personalInfoState = viewModel.personalInfoState,
        onBackClick = onBackClick,
        onCompleterClicked = viewModel::registerUser,
        onClearError = viewModel::clearError,
        onNavigateToDnsSettings = onNavigateToDnsSettings,
        onResetState = viewModel::resetState,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegistrationContent(
    registrationUiState: RegistrationUiState,
    basicInfoState: BasicInfoState,
    securityQuestionsState: SecurityQuestionsState,
    personalInfoState: PersonalInfoState,
    onBackClick: () -> Unit,
    onCompleterClicked: () -> Unit,
    onClearError: () -> Unit = {},
    onNavigateToDnsSettings: () -> Unit = {},
    onResetState: () -> Unit = {},
) {
    val context = LocalContext.current
    LaunchedEffect(registrationUiState) {
        if (registrationUiState is RegistrationUiState.Success) {
            Toast.makeText(context, "注册成功，请登录", Toast.LENGTH_SHORT).show()
            onResetState()
            onBackClick()
        }
    }

    val authError = (registrationUiState as? RegistrationUiState.Error)?.let { error ->
        val failure = error.failure ?: classifyRejectedAuth(
            isLogin = false,
            code = null,
            errorCode = null,
            message = error.message,
        )
        failure.toUiModel(isLogin = false)
    }

    val steps = listOf(
        WizardStep(
            title = "基本信息",
            content = { errorMessage ->
                BasicInfoStep(
                    state = basicInfoState,
                    errorMessage = errorMessage,
                    onFieldChanged = onClearError,
                )
            },
            validate = {
                basicInfoState.validate()
            }
        ),
        WizardStep(
            title = "安全问题",
            content = { errorMessage ->
                SecurityQuestionsStep(
                    state = securityQuestionsState,
                    errorMessage = errorMessage,
                    onFieldChanged = onClearError,
                )
            },
            validate = {
                securityQuestionsState.validate()
            },
        ),
        WizardStep(
            title = "个人信息",
            content = { errorMessage ->
                PersonalInfoStep(
                    state = personalInfoState,
                    errorMessage = errorMessage,
                    onFieldChanged = onClearError,
                )
            },
            validate = {
                personalInfoState.validate()
            }
        ),
    )
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("注册") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                }
            )
        }
    ) { innerPadding ->
        Wizard(
            steps = steps,
            isSubmitting = registrationUiState is RegistrationUiState.Loading,
            submitErrorContent = if (authError != null) {
                {
                    AuthErrorBanner(
                        error = authError,
                        modifier = Modifier.padding(top = 12.dp),
                        onOpenDnsSettings = onNavigateToDnsSettings,
                        onDismiss = onClearError,
                    )
                }
            } else {
                null
            },
            onComplete = onCompleterClicked,
            modifier = Modifier.padding(innerPadding)
        )
    }
}