package com.map2drone.flight.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.map2drone.flight.library.MissionLibraryRepository
import com.map2drone.flight.library.resolveSelectedMission
import com.map2drone.flight.live.AircraftLiveStateProvider
import com.map2drone.flight.ui.components.toMissionCardModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fase 14E — home dashboard state: SelectedMission + AircraftLiveState → HomeState.
 * System status consumes the same live source as Fly; missing data stays "—".
 */
class HomeViewModel(
    private val library: MissionLibraryRepository,
    private val selectedMissionId: StateFlow<String?>,
    private val liveStateProvider: AircraftLiveStateProvider,
    private val onInvalidSelection: () -> Unit,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(selectedMissionId, liveStateProvider.liveState) { id, live -> id to live }
                .collect { (id, live) ->
                    val summary = withContext(Dispatchers.IO) { resolveSelectedMission(library, id) }
                    if (id != null && summary == null) {
                        onInvalidSelection()
                    }
                    _state.value = combineHomeState(summary?.toMissionCardModel(), live)
                }
        }
    }
}
