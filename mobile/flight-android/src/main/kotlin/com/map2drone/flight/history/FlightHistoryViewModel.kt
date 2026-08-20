package com.map2drone.flight.history

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FlightHistoryViewModel(
    private val history: FlightHistoryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<List<FlightHistoryEntry>>(emptyList())
    val state: StateFlow<List<FlightHistoryEntry>> = _state.asStateFlow()

    fun refresh() {
        _state.value = history.list()
    }
}