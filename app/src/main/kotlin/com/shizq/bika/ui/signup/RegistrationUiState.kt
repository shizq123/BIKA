package com.shizq.bika.ui.signup

import com.shizq.bika.core.data.repository.AuthFailure

sealed interface RegistrationUiState {
    data object None : RegistrationUiState

    data object Loading : RegistrationUiState

    data object Success : RegistrationUiState

    data class Error(
        val message: String,
        val failure: AuthFailure? = null,
    ) : RegistrationUiState
}