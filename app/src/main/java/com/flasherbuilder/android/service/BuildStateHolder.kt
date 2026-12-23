package com.flasherbuilder.android.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class JobStatus { IDLE, RUNNING, SUCCESS, CANCELLED, ERROR }

data class BuildRuntimeState(
    val status: JobStatus = JobStatus.IDLE,
    val activeAction: String = "",
    val summaryMessage: String = "",
    val currentStepText: String = "",
    val progressPercent: Int = -1,
    val logs: List<String> = emptyList(),
    val downloadedOtaPath: String? = null,
    val downloadedOtaRole: String = "",
)

object BuildStateHolder {
    private const val MAX_LOG_LINES = 3000
    private const val OTA_RESULT_PREFIX = "@@OTA_RESULT "

    // Matches percentages like "45%", "(45%)", "45.6%"
    private val PERCENT_REGEX = Regex("""(?<!\d)(\d{1,3})(?:\.\d+)?%""")
    // Matches step indicators like "STEP 2/5", "Step 2 / 5", "[2/5]"
    private val STEP_REGEX = Regex("""(?i)(?:STEP\s+|\[)(\d{1,2})\s*/\s*(\d{1,2})""")

    private val _state = MutableStateFlow(BuildRuntimeState())
    val state: StateFlow<BuildRuntimeState> = _state.asStateFlow()

    fun startJob(action: String, summaryMessage: String, initialLog: String) {
        _state.value = BuildRuntimeState(
            status = JobStatus.RUNNING,
            activeAction = action,
            summaryMessage = summaryMessage,
            currentStepText = summaryMessage,
            progressPercent = -1,
            logs = listOf(initialLog),
            downloadedOtaPath = null,
            downloadedOtaRole = "",
        )
    }

    fun appendLog(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return

        if (trimmed.startsWith(OTA_RESULT_PREFIX)) {
            val payload = trimmed.removePrefix(OTA_RESULT_PREFIX).trim()
            try {
                val obj = JSONObject(payload)
                val file = obj.optString("file", "")
                val role = obj.optString("role", "ota")
                if (file.isNotBlank()) {
                    _state.update {
                        it.copy(
                            downloadedOtaPath = file,
                            downloadedOtaRole = role,
                        )
                    }
                }
            } catch (_: Throwable) {
                // Ignore malformed marker
            }
            return
        }

        _state.update { current ->
            val nextLogs = if (current.logs.size >= MAX_LOG_LINES) {
                current.logs.drop(1) + trimmed
            } else {
                current.logs + trimmed
            }

            val parsedPercent = parseProgressPercent(trimmed, current.progressPercent)
            val nextStep = if (trimmed.startsWith("===") || trimmed.startsWith("STEP ", ignoreCase = true) || parsedPercent != current.progressPercent) {
                trimmed.take(120)
            } else {
                current.currentStepText
            }

            current.copy(
                logs = nextLogs,
                progressPercent = parsedPercent,
                currentStepText = nextStep,
            )
        }
    }

    private fun parseProgressPercent(line: String, fallback: Int): Int {
        val pctMatch = PERCENT_REGEX.findAll(line).lastOrNull()
        if (pctMatch != null) {
            val value = pctMatch.groupValues[1].toIntOrNull()
            if (value != null && value in 0..100) {
                return value
            }
        }
        val stepMatch = STEP_REGEX.find(line)
        if (stepMatch != null) {
            val cur = stepMatch.groupValues[1].toIntOrNull()
            val total = stepMatch.groupValues[2].toIntOrNull()
            if (cur != null && total != null && total > 0 && cur in 1..total) {
                return (((cur - 1).toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 99)
            }
        }
        return fallback
    }

    fun finishJob(status: JobStatus, message: String) {
        _state.update {
            it.copy(
                status = status,
                summaryMessage = message,
                progressPercent = if (status == JobStatus.SUCCESS) 100 else it.progressPercent,
            )
        }
    }

    fun dismissStatus() {
        _state.update { current ->
            if (current.status == JobStatus.RUNNING) {
                current
            } else {
                BuildRuntimeState()
            }
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList(), summaryMessage = "") }
    }
}
