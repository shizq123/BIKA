package com.shizq.bika.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val readingHistory: ReadingHistoryRepository,
) : ViewModel() {
    val historiesWithReadChapters = readingHistory.histories
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )
    private val _dialogState = MutableStateFlow<DialogState>(DialogState.Hidden)
    val dialogState: StateFlow<DialogState> = _dialogState.asStateFlow()

    /**
     * 请求显示“删除单条”的确认对话框。
     */
    fun requestClearHistory(comicId: String, title: String) {
        _dialogState.value = DialogState.ConfirmDeleteOne(comicId, title)
    }

    /**
     * 请求显示“清空全部”的确认对话框。
     */
    fun requestClearAllHistory() {
        _dialogState.value = DialogState.ConfirmDeleteAll
    }

    fun confirmDeletion() {
        when (val state = _dialogState.value) {
            is DialogState.ConfirmDeleteOne -> {
                viewModelScope.launch {
                    readingHistory.deleteHistory(state.comicId)
                }
            }

            is DialogState.ConfirmDeleteAll -> {
                viewModelScope.launch {
                    readingHistory.clearHistories()
                }
            }

            DialogState.Hidden -> { /* Do nothing */
            }
        }
        dismissDialog()
    }

    fun dismissDialog() {
        _dialogState.value = DialogState.Hidden
    }
}

sealed interface DialogState {
    data object Hidden : DialogState
    data class ConfirmDeleteOne(val comicId: String, val title: String) : DialogState
    data object ConfirmDeleteAll : DialogState
}