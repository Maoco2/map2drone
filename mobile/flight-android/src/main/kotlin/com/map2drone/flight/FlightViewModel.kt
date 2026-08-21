package com.map2drone.flight

import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.FlightHistoryRepository
import com.map2drone.flight.history.toFlightResult
import com.map2drone.flight.preflight.PreflightResult
import com.map2drone.flight.session.FlightSession
import com.map2drone.flight.session.FlightSummary
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.session.PlatformAdapters
import com.map2drone.flight.session.SessionUiState
import com.map2drone.m2d.log.PlatformMetadata
import com.map2drone.flight.mission.MissionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

/** Reads raw mission text for a given id/URI (implemented with SAF or the library in the UI). */
fun interface MissionSource {
    suspend fun read(uri: String): Result<String>
}

/** Complete state of the Flight screen. */
data class FlightUiState(
    val missionLoaded: Boolean = false,
    val missionName: String = "",
    val missionLineage: String = "",
    val missionVersion: Int = 0,
    val waypointCount: Int = 0,
    val missionType: String = "",
    val waypoints: List<Coordinate> = emptyList(),
    val home: Coordinate? = null,
    val error: String? = null,
    val session: SessionUiState = SessionUiState(),
    val aircraftType: AircraftType? = null,
    val capabilities: AircraftCapabilities? = null,
    val connected: Boolean = false,
    val canStart: Boolean = false,
    val sessionId: String? = null,
    val historySaved: String? = null,
)

/**
 * Presentation + orchestration only. All flight logic lives in m2d-core via a
 * [FlightSession]; the ViewModel only opens missions, forwards operator intents,
 * maps session state into [FlightUiState] and persists the Flight History entry
 * when a session ends.
 */
class FlightViewModel(
    private val missionSource: MissionSource,
    private val logSink: LogSink,
    private val history: FlightHistoryRepository,
    private val platformAdapters: PlatformAdapters? = null,
    private val platformMetadata: PlatformMetadata? = null,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope get() = coroutineScope ?: viewModelScope

    private var session: FlightSession? = null
    private var waypoints: List<Coordinate> = emptyList()
    private var home: Coordinate? = null
    private var canStart = false
    private var initialBatteryPercent = 0.0
    private var recordedSessionId: String? = null

    private val _state = MutableStateFlow(FlightUiState())
    val state: StateFlow<FlightUiState> = _state.asStateFlow()

    fun openMission(id: String, preflight: PreflightResult? = null) {
        canStart = preflight?.canStart ?: false
        recordedSessionId = null
        initialBatteryPercent = 0.0
        _state.update { it.copy(canStart = canStart, historySaved = null, sessionId = null) }
        scope.launch {
            _state.update { it.copy(error = null) }
            missionSource.read(id)
                .onSuccess { raw ->
                    MissionRepository.open(raw)
                        .onSuccess { doc -> loadDocument(doc) }
                        .onFailure { e ->
                            _state.update { it.copy(error = e.message ?: "invalid .m2d", missionLoaded = false) }
                        }
                }
                .onFailure { e ->
                    _state.update { it.copy(error = e.message ?: "cannot read mission file", missionLoaded = false) }
                }
        }
    }

    fun start() = scope.launch {
        if (canStart) session?.start()
    }

    fun pause() = scope.launch { session?.pause() }
    fun resume() = scope.launch { session?.resume() }
    fun abort() = scope.launch { session?.abort() }
    fun rth() = scope.launch { session?.rth() }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private suspend fun loadDocument(doc: com.map2drone.m2d.mission.MissionDocument) {
        session?.dispose()
        val newSession = FlightSession(
            doc,
            logSink = logSink,
            scope = scope,
            adapters = platformAdapters,
            platformMetadata = platformMetadata,
        )
        waypoints = doc.waypoints.map { it.toCoordinate() }
        home = doc.waypoints.firstOrNull()?.toCoordinate()
        session = newSession
        newSession.connect()
        scope.launch { newSession.state.collect { s -> publish(newSession, s) } }
        _state.update {
            it.copy(
                missionLoaded = true,
                missionName = doc.name,
                missionLineage = doc.lineageId,
                missionVersion = doc.missionVersion,
                waypointCount = doc.waypoints.size,
                missionType = doc.missionType,
                waypoints = waypoints,
                home = home,
                aircraftType = newSession.aircraftType,
                capabilities = newSession.capabilities,
                connected = true,
                error = null,
            )
        }
    }

    private fun publish(session: FlightSession, s: SessionUiState) {
        if (initialBatteryPercent == 0.0 && s.telemetry != null) {
            initialBatteryPercent = s.telemetry.batteryPercent
        }
        _state.update {
            it.copy(
                session = s,
                sessionId = session.sessionIdHex,
            )
        }
        s.summary?.let { recordHistory(session, it) }
    }

    private fun recordHistory(session: FlightSession, summary: FlightSummary) {
        val sessionId = session.sessionIdHex ?: return
        if (recordedSessionId == sessionId) return
        recordedSessionId = sessionId
        val entry = FlightHistoryEntry(
            sessionId = sessionId,
            lineageId = session.document.lineageId,
            missionVersion = session.document.missionVersion,
            missionName = session.document.name,
            startedAtEpochMs = session.sessionStartedAtMs,
            endedAtEpochMs = System.currentTimeMillis(),
            durationMs = summary.durationMs,
            result = summary.toFlightResult(),
            distanceMeters = summary.distanceFlownMeters,
            photosCaptured = summary.photosCaptured,
            initialBatteryPercent = initialBatteryPercent,
            finalBatteryPercent = summary.finalBatteryPercent,
            safetyEventsCount = summary.safetyEvents.size,
            logPath = summary.logSaved,
        )
        scope.launch {
            history.record(entry)
            _state.update { it.copy(historySaved = sessionId) }
        }
    }

    override fun onCleared() {
        session?.dispose()
    }
}