package com.map2drone.flight.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State of the Mission Library screen. */
data class LibraryUiState(
    val missions: List<LibraryEntry> = emptyList(),
    val recents: List<LibraryEntry> = emptyList(),
    val importing: Boolean = false,
    val importError: String? = null,
)

class MissionLibraryViewModel(
    private val library: MissionLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    fun refresh() {
        _state.update { it.copy(missions = library.list(), recents = library.recent()) }
    }

    fun import(raw: String, sourceName: String, onImported: (LibraryEntry) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(importing = true, importError = null) }
            library.import(raw, sourceName)
                .onSuccess { entry ->
                    refresh()
                    onImported(entry)
                }
                .onFailure { e ->
                    _state.update { it.copy(importError = e.message ?: "cannot import mission") }
                }
            _state.update { it.copy(importing = false) }
        }
    }

    fun remove(id: String) {
        library.remove(id)
        refresh()
    }

    fun open(id: String, onOpen: (String) -> Unit) {
        library.markOpened(id)
        refresh()
        onOpen(id)
    }
}