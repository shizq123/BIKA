package com.shizq.bika.ui.signin

import androidx.compose.runtime.Immutable
import com.shizq.bika.ui.auth.AuthErrorUiModel

@Immutable
data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val rememberPassword: Boolean = false,
    val error: AuthErrorUiModel? = null,
    val isSuccess: Boolean = false,
    val isAuthenticating: Boolean = false,
    val usernameIsEmpty: Boolean = false,
    val passwordIsEmpty: Boolean = false
) {
    val errorMessage: String?
        get() = error?.title
}

sealed interface LoginAction {
    data class UsernameChanged(val username: String) : LoginAction
    data class PasswordChanged(val password: String) : LoginAction
    data class ToggleRememberPassword(val checked: Boolean) : LoginAction

    data object ClearError : LoginAction
    data object SubmitLogin : LoginAction
    data object ResetSuccessState : LoginAction
}