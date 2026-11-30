package com.shizq.bika.ui.signup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shizq.bika.core.data.repository.AuthRepository
import com.shizq.bika.core.data.repository.RegistrationForm
import com.shizq.bika.core.data.repository.RegistrationOutcome
import com.shizq.bika.core.data.repository.SecurityAnswer
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class RegistrationViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {
    val registrationState = MutableStateFlow<RegistrationUiState>(RegistrationUiState.None)
    val basicInfoState = BasicInfoState()
    val securityQuestionsState = SecurityQuestionsState()
    val personalInfoState = PersonalInfoState()

    fun registerUser() {
        viewModelScope.launch {
            registrationState.update { RegistrationUiState.Loading }

            val basicInfoData = basicInfoState.toData()
            val securityData = securityQuestionsState.toData()
            val personalData = personalInfoState.toData()
            val questions = securityData.questions

            // 1. 前置守卫校验：安全问题数量与内容非空防御
            if (questions.size < 3 || questions.take(3).any { it.question.isBlank() || it.answer.isBlank() }) {
                registrationState.update { RegistrationUiState.Error("请完整设置 3 个安全问题及答案") }
                return@launch
            }

            try {
                // 成功后的用户名/密码保存（供登录页预填）由仓储负责
                val outcome = authRepository.register(
                    RegistrationForm(
                        username = basicInfoData.email,
                        password = basicInfoData.password,
                        nickname = basicInfoData.nickname,
                        birthday = personalData.birthday,
                        gender = personalData.gender,
                        // 只取前 3 组：服务端固定 3 个密保问题
                        securityQuestions = questions.take(3).map {
                            SecurityAnswer(question = it.question, answer = it.answer)
                        },
                    ),
                )
                when (outcome) {
                    RegistrationOutcome.Success ->
                        registrationState.update { RegistrationUiState.Success }

                    is RegistrationOutcome.Rejected ->
                        registrationState.update { RegistrationUiState.Error(outcome.message) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                registrationState.update { RegistrationUiState.Error(e.message ?: "未知网络异常") }
            }
        }
    }
}