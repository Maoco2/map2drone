package com.map2drone.flight.review

import androidx.lifecycle.ViewModel
import com.map2drone.flight.history.FlightHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FlightReviewViewModel(
    private val history: FlightHistoryRepository,
    private val logFileReader: (String) -> ByteArray?,
) : ViewModel() {

    private val _state = MutableStateFlow(LogReviewSummary(integrity = LogIntegrity.READ_ERROR))
    val state: StateFlow<LogReviewSummary> = _state.asStateFlow()

    fun load(sessionId: String) {
        val entry = history.get(sessionId)
        if (entry == null) {
            _state.value = LogReviewSummary(integrity = LogIntegrity.READ_ERROR, error = "session not found")
            return
        }
        val path = entry.logPath
        if (path == null) {
            _state.value = LogReviewSummary(integrity = LogIntegrity.READ_ERROR, error = "log not saved for this session")
            return
        }
        val bytes = logFileReader(path)
        if (bytes == null) {
            _state.value = LogReviewSummary(integrity = LogIntegrity.READ_ERROR, error = "cannot read log file")
            return
        }
        _state.value = LogReviewService.review(bytes)
    }
}