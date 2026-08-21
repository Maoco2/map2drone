package com.map2drone.flight.preflight

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.library.MissionLibraryRepository
import com.map2drone.flight.mission.MissionRepository
import com.map2drone.m2d.mission.MissionDocument
import com.map2drone.m2d.sim.SimulatorAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PreflightUiState(
    val running: Boolean = false,
    val result: PreflightResult? = null,
    val error: String? = null,
    val missionName: String = "",
)

class PreflightViewModel(
    private val library: MissionLibraryRepository,
    private val service: PreflightService = PreflightService(),
    private val allowsMissionExecution: Boolean = true,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope get() = coroutineScope ?: viewModelScope

    private val _state = MutableStateFlow(PreflightUiState())
    val state: StateFlow<PreflightUiState> = _state.asStateFlow()

    fun run(missionId: String) {
        scope.launch {
            _state.update { it.copy(running = true, error = null, result = null) }
            val entry = library.get(missionId)
            if (entry == null) {
                _state.update { it.copy(running = false, error = "mission not found") }
                return@launch
            }
            if (entry.integrity != MissionIntegrity.VALID) {
                _state.update {
                    it.copy(
                        running = false,
                        missionName = entry.name,
                        result = blockedResult("Mission integrity is ${entry.integrity.name} — cannot preflight"),
                    )
                }
                return@launch
            }
            val document: MissionDocument? = library.readMissionRaw(missionId)
                .getOrNull()
                ?.let { raw -> MissionRepository.open(raw).getOrNull() }
            if (document == null) {
                _state.update {
                    it.copy(running = false, error = "mission cannot be read", missionName = entry.name)
                }
                return@launch
            }
            val aircraft = SimulatorAdapter(document)
            val telemetry = if (aircraft.connect().isSuccess) aircraft.advance() else null
            val result = service.evaluate(
                integrity = entry.integrity,
                document = document,
                aircraft = aircraft,
                telemetry = telemetry,
                rtk = telemetry?.rtk,
                allowsMissionExecution = allowsMissionExecution,
            )
            _state.update { it.copy(running = false, result = result, missionName = entry.name) }
        }
    }

    private fun blockedResult(message: String): PreflightResult {
        val check = PreflightCheck("mission", "Mission", CheckStatus.FAIL, message)
        return PreflightResult(checks = listOf(check), canStart = false, warnings = emptyList())
    }
}