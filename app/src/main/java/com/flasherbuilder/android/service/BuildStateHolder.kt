package com.flasherbuilder.android.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class JobStatus { IDLE, RUNNING, SUCCESS, CANCELLED, ERROR }

data class BuildRuntimeState(
    val status: JobStatus = JobStatus.IDLE,
    val activeAction: String = "",
    val summaryMessage: String = "",
    val logs: List<String> = emptyList(),
)

object BuildStateHolder {
    private const val MAX_LOG_LINES = 3000

    private val _state = MutableStateFlow(BuildRuntimeState())
    val state: StateFlow<BuildRuntimeState> = _state.asStateFlow()

    fun startJob(action: String) {
        _state.value = BuildRuntimeState(
            status = JobStatus.RUNNING,
            activeAction = action,
            summaryMessage = "Đang chạy tác vụ: $action...",
            logs = listOf("=== Bắt đầu tác vụ: $action ==="),
        )
    }

    fun appendLog(line: String) {
        _state.update { current ->
            val next = if (current.logs.size >= MAX_LOG_LINES) {
                current.logs.drop(1) + line
            } else {
                current.logs + line
            }
            current.copy(logs = next)
        }
    }

    fun finishJob(status: JobStatus, message: String) {
        _state.update { it.copy(status = status, summaryMessage = message) }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList(), summaryMessage = "") }
    }
}
