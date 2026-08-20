package com.map2drone.flight.library

import androidx.lifecycle.ViewModel
import com.map2drone.m2d.mission.MissionDocument
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MissionDetailViewModel(
    private val library: MissionLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<MissionDetail?>(null)
    val state: StateFlow<MissionDetail?> = _state.asStateFlow()

    fun load(missionId: String) {
        val entry = library.get(missionId) ?: return
        if (entry.integrity != MissionIntegrity.VALID) {
            _state.value = MissionDetail(
                entry = entry,
                altitudeMeters = null,
                speedMps = null,
                captureMode = "—",
                captureIntervalSeconds = null,
                turnRadiusMeters = null,
                droneName = null,
                cameraName = null,
            )
            return
        }
        val document: MissionDocument = library.readMissionRaw(missionId)
            .getOrNull()
            ?.let { raw -> com.map2drone.flight.mission.MissionRepository.open(raw).getOrNull() }
            ?: return
        _state.value = buildMissionDetail(entry, document)
    }
}