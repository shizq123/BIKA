@file:OptIn(ExperimentalCoroutinesApi::class)

package com.shizq.bika.ui.signin

import com.freeletics.flowredux2.ChangeableState
import com.freeletics.flowredux2.ChangedState
import com.freeletics.flowredux2.FlowReduxStateMachineFactory
import com.freeletics.flowredux2.initializeWith
import com.shizq.bika.core.data.repository.AuthFailure
import com.shizq.bika.core.data.repository.AuthFailureKind
import com.shizq.bika.core.data.repository.AuthRepository
import com.shizq.bika.core.data.repository.LoginOutcome
import com.shizq.bika.core.data.repository.classifyAuthThrowable
import com.shizq.bika.ui.auth.AuthErrorUiModel
import com.shizq.bika.ui.auth.toUiModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.coroutines.cancellation.CancellationException

class AuthenticationStateMachineFactory(
    private val authRepository: AuthRepository,
    private val username: String,
    private val password: String,
    private val rememberPassword: Boolean
) : FlowReduxStateMachineFactory<AuthState, LoginAction>() {
    init {
        initializeWith { AuthState.Authenticating }
        spec {
            inState<AuthState.Authenticating> {
                onEnter { performLogin() }
            }
        }
    }

    private suspend fun ChangeableState<AuthState.Authenticating>.performLogin(): ChangedState<AuthState> {
        return try {
            if (username.isBlank() || password.isEmpty()) {
                return override {
                    AuthState.Error(
                        AuthFailure(AuthFailureKind.EMPTY_CREDENTIALS).toUiModel(isLogin = true),
                    )
                }
            }

            // 凭证落盘与会话闸门重置都在仓储里完成（且不受调用方取消影响）
            when (val outcome = authRepository.login(username.trim(), password, rememberPassword)) {
                LoginOutcome.Success -> override { AuthState.Success }

                is LoginOutcome.Rejected -> override {
                    AuthState.Error(outcome.failure.toUiModel(isLogin = true))
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            override {
                AuthState.Error(classifyAuthThrowable(e, isLogin = true).toUiModel(isLogin = true))
            }
        }
    }
}

sealed interface AuthState {
    data object Authenticating : AuthState
    data object Success : AuthState
    data class Error(val error: AuthErrorUiModel) : AuthState
}