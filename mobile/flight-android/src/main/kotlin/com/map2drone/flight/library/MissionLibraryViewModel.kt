package com.map2drone.flight.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State of the Mission Library screen. */
data class LibraryUiState(
    val missions: List<MissionSummary> = emptyList(),
    val recents: List<MissionSummary> = emptyList(),
    val importing: Boolean = false,
    val importError: String? = null,
)

class MissionLibraryViewModel(
    private val library: MissionLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            val summaries = withContext(Dispatchers.Default) {
                library.list().map { entry ->
                    buildMissionSummary(entry, library.readMissionRaw(entry.id).getOrNull())
                }
            }
            _state.update {
                it.copy(
                    missions = summaries,
                    recents = summaries
                        .sortedByDescending { s -> s.entry.lastOpenedAtEpochMs ?: s.entry.importedAtEpochMs }
                        .take(5),
                )
            }
        }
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
