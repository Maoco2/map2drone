package com.map2drone.flight.platform

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.map2drone.flight.session.LogSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Drives the DJI CONNECTION TEST screen: live platform state + connect/disconnect.
 * Also records a diagnostic ``.m2dlog`` ([ConnectionTestRecorder]) of the session
 * for the Fase 13B-HW validation evidence.
 */
class ConnectionTestViewModel(
    private val platform: FlightPlatform,
    logSink: LogSink,
    private val coroutineScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope get() = coroutineScope ?: viewModelScope

    val state: StateFlow<ConnectionTestUiState> = platform.connectionTest

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _logPath = MutableStateFlow<String?>(null)
    val logPath: StateFlow<String?> = _logPath.asStateFlow()

    private val recorder = ConnectionTestRecorder(
        metadata = { platform.platformMetadata },
        logSink = logSink,
    )

    init {
        if (!platform.connectionTest.value.isSimulator) {
            recorder.start()
            scope.launch { platform.connectionTest.collect { s -> recorder.onState(s) } }
        }
    }

    fun connect() {
        scope.launch {
            _busy.value = true
            platform.connect()
            platform.refreshHomePoint()
            _busy.value = false
        }
    }

    fun disconnect() {
        scope.launch { platform.disconnect() }
    }

    fun refreshHomePoint() {
        scope.launch { platform.refreshHomePoint() }
    }

    /** Runs the read-only flight-control capability probe (Fase 13C-A). */
    fun probeCapabilities() {
        scope.launch {
            _busy.value = true
            platform.probeCapabilities()
            _busy.value = false
        }
    }

    /** Fase 13C-B — read-only virtual-stick availability check. */
    fun checkVirtualStick() {
        scope.launch {
            _busy.value = true
            platform.checkVirtualStick()
            _busy.value = false
        }
    }

    /** Fase 13C-B — enable virtual stick (flight-safety guarded). */
    fun enableVirtualStick() {
        scope.launch {
            _busy.value = true
            platform.enableVirtualStick()
            _busy.value = false
        }
    }

    /** Fase 13C-B — disable virtual stick (rollback / manual disable). */
    fun disableVirtualStick() {
        scope.launch {
            _busy.value = true
            platform.disableVirtualStick()
            _busy.value = false
        }
    }

    /** Fase 13C-C — start the ZERO-VELOCITY command stream (motors off). */
    fun startVirtualStickCommandTest() {
        scope.launch {
            _busy.value = true
            platform.startVirtualStickCommandTest()
            _busy.value = false
        }
    }

    /** Fase 13C-C-P1 — start the fixed P1_MOTORS_OFF script (motors off). */
    fun startVirtualStickScript() {
        scope.launch {
            _busy.value = true
            platform.startVirtualStickScript()
            _busy.value = false
        }
    }

    /** Fase 13C-C — graceful stop of the command stream. */
    fun stopVirtualStickCommandTest() {
        platform.stopVirtualStickCommandTest()
    }

    /** Fase 13C-C — simulate heartbeat loss (watchdog validation). */
    fun simulateHeartbeatLoss() {
        platform.simulateHeartbeatLoss()
    }

    /** Fase 13C-C — emergency: ZERO hold + Disable VS. */
    fun emergencyVirtualStick() {
        platform.emergencyVirtualStick()
    }

    override fun onCleared() {
        val saved = recorder.stop()
        if (saved != null) _logPath.value = saved
    }
}