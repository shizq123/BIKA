@file:OptIn(ExperimentalCoroutinesApi::class)

package com.shizq.bika.ui.signin

import com.freeletics.flowredux2.ChangeableState
import com.freeletics.flowredux2.ChangedState
import com.freeletics.flowredux2.FlowReduxStateMachineFactory
import com.freeletics.flowredux2.initializeWith
import com.shizq.bika.core.data.repository.AuthRepository
import jakarta.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi

class LoginStateMachineFactory @Inject constructor(
    private val authRepository: AuthRepository,
) : FlowReduxStateMachineFactory<LoginUiState, LoginAction>() {

    init {
        initializeWith { LoginUiState() }

        spec {
            inState<LoginUiState> {
                onEnter { loadInitialCredentials() }

                on<LoginAction.UsernameChanged> {
                    mutate {
                        copy(
                            username = it.username,
                            usernameIsEmpty = it.username.isEmpty(),
                            error = null,
                        )
                    }
                }

                on<LoginAction.PasswordChanged> {
                    mutate {
                        copy(
                            password = it.password,
                            passwordIsEmpty = it.password.isEmpty(),
                            error = null,
                        )
                    }
                }

                on<LoginAction.ToggleRememberPassword> {
                    mutate { copy(rememberPassword = it.checked) }
                }

                on<LoginAction.ClearError> {
                    mutate {
                        copy(
                            isSuccess = false,
                            error = null,
                        )
                    }
                }
                on<LoginAction.ResetSuccessState> {
                    mutate { copy(isSuccess = false) }
                }
                onActionStartStateMachine<LoginAction.SubmitLogin, AuthState>(
                    stateMachineFactoryBuilder = {
                        AuthenticationStateMachineFactory(
                            authRepository = authRepository,
                            username = snapshot.username,
                            password = snapshot.password,
                            rememberPassword = snapshot.rememberPassword
                        )

                    }
                ) { childState ->
                    when (childState) {
                        is AuthState.Authenticating -> mutate {
                            copy(
                                isAuthenticating = true,
                                error = null,
                                usernameIsEmpty = username.isBlank(),
                                passwordIsEmpty = password.isEmpty(),
                            )
                        }

                        is AuthState.Success -> mutate {
                            copy(
                                isAuthenticating = false,
                                isSuccess = true,
                                error = null,
                            )
                        }

                        is AuthState.Error -> mutate {
                            copy(
                                isAuthenticating = false,
                                error = childState.error,
                                usernameIsEmpty = username.isBlank(),
                                passwordIsEmpty = password.isEmpty(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun ChangeableState<LoginUiState>.loadInitialCredentials(): ChangedState<LoginUiState> {
        val credentials = authRepository.savedCredentials()

        return mutate {
            val newUsername = username.ifEmpty { credentials.username ?: "" }
            val newPassword = password.ifEmpty { credentials.password ?: "" }

            copy(
                username = newUsername,
                password = newPassword,
                rememberPassword = !credentials.password.isNullOrEmpty()
            )
        }
    }
}