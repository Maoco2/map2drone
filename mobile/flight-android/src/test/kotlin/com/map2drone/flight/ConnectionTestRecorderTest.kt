package com.map2drone.flight

import com.map2drone.dji.bridge.DjiStubCapability
import com.map2drone.dji.bridge.DjiStubCapabilityProbe
import com.map2drone.dji.bridge.DjiStubCapabilitySource
import com.map2drone.dji.bridge.DjiStubCapabilityStatus
import com.map2drone.dji.bridge.DjiStubGpsStatus
import com.map2drone.dji.bridge.DjiStubVirtualStickState
import com.map2drone.flight.platform.ConnectionTestRecorder
import com.map2drone.flight.platform.ConnectionTestUiState
import com.map2drone.flight.platform.VirtualStickCommandUiState
import com.map2drone.flight.platform.VirtualStickUiState
import com.map2drone.flight.session.LogSink
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.log.M2dLogReader
import com.map2drone.m2d.log.M2dLogResult
import com.map2drone.m2d.log.PlatformMetadata
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ConnectionTestRecorderTest {

    private var savedName: String? = null
    private var savedBytes: ByteArray? = null

    private val logSink = LogSink { name, bytes ->
        savedName = name
        savedBytes = bytes
        "/fake/$name"
    }

    private fun telemetry(battery: Double = 88.0): TelemetrySnapshot = TelemetrySnapshot(
        timestampMs = 0,
        latitude = 41.39,
        longitude = 2.16,
        altitudeMslMeters = 100.0,
        headingDeg = 45.0,
        groundSpeedMps = 5.0,
        batteryPercent = battery,
        gpsStatus = GpsStatus.FIXED,
        rtk = RtkSnapshot(RtkStatus.NONE),
        isArmed = true,
        mode = "AUTO",
    )

    private fun recorder(clock: () -> Long = { 1000L }): ConnectionTestRecorder =
        ConnectionTestRecorder(
            metadata = { PlatformMetadata(generation = "V4", model = "AIR_2S", firmwareVersion = "04.18.00.18") },
            logSink = logSink,
            clock = clock,
        )

    private fun state(
        phase: String = "NOT_INITIALIZED",
        connection: String = "DISCONNECTED",
        error: String? = null,
        telemetry: TelemetrySnapshot? = null,
    ) = ConnectionTestUiState(
        phaseLabel = phase,
        connectionLabel = connection,
        lastError = error,
        telemetry = telemetry,
    )

    @Test
    fun recordsPlatformEventsAndTelemetry() {
        var now = 1000L
        val recorder = recorder(clock = { now })
        recorder.start()
        recorder.onState(state(phase = "REGISTERING", connection = "CONNECTING"))
        now = 1100
        recorder.onState(state(phase = "READY", connection = "CONNECTED"))
        now = 2100
        recorder.onState(state(phase = "READY", connection = "CONNECTED", telemetry = telemetry()))
        now = 3100
        recorder.onState(state(phase = "READY", connection = "CONNECTED", telemetry = telemetry(battery = 87.0)))
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log

        assertEquals(7, log.recordCount)
        assertIs<com.map2drone.m2d.log.FlightRecord.Platform>(log.records[0])
        val platform = log.records[0] as com.map2drone.m2d.log.FlightRecord.Platform
        assertEquals("V4", platform.generation)
        assertEquals("AIR_2S", platform.model)
        assertEquals("04.18.00.18", platform.firmwareVersion)

        val events = log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>()
        assertEquals(4, events.size)
        assertTrue(events.any { it.message == "sdk:REGISTERING" })
        assertTrue(events.any { it.message == "sdk:READY" })
        assertTrue(events.any { it.message == "connection:CONNECTING" })
        assertTrue(events.any { it.message == "connection:CONNECTED" })

        val tels = log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Telemetry>()
        assertEquals(2, tels.size)
    }

    @Test
    fun recordsDisconnectReconnectAndErrors() {
        var now = 1000L
        val recorder = recorder(clock = { now })
        recorder.start()
        recorder.onState(state(phase = "READY", connection = "CONNECTED"))
        now = 2000
        recorder.onState(state(phase = "READY", connection = "CONNECTING", error = "PRODUCT_DISCONNECTED"))
        now = 3000
        recorder.onState(state(phase = "READY", connection = "CONNECTED"))
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log

        val messages = log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>().map { it.message }
        assertTrue(messages.contains("connection:CONNECTED"))
        assertTrue(messages.contains("connection:CONNECTING"))
        assertTrue(messages.contains("error:PRODUCT_DISCONNECTED"))
        assertEquals(2, messages.count { it == "connection:CONNECTED" }, "reconnect must be recorded")
    }

    @Test
    fun stopWithoutStartReturnsNull() {
        val recorder = recorder()
        assertEquals(null, recorder.stop())
        assertEquals(null, savedName)
    }

    @Test
    fun savesDiagnosticFileName() {
        val recorder = recorder(clock = { 1234567890L })
        recorder.start()
        recorder.stop()
        assertNotNull(savedName)
        assertTrue(savedName!!.startsWith("dji-diag_1234567890.m2dlog"))
    }

    @Test
    fun recordsCapabilityProbeAsDiagnosticEvent() {
        val recorder = recorder(clock = { 1000L })
        recorder.start()
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                capabilityProbe = listOf(
                    DjiStubCapabilityProbe(
                        capability = DjiStubCapability.VIRTUAL_STICK_AVAILABLE,
                        status = DjiStubCapabilityStatus.SUPPORTED,
                        source = DjiStubCapabilitySource.HW_CONFIRMED,
                        api = "FlightController.isVirtualStickControlModeAvailable",
                        evidence = "=true",
                    ),
                    DjiStubCapabilityProbe(
                        capability = DjiStubCapability.WAYPOINT_1,
                        status = DjiStubCapabilityStatus.UNSUPPORTED,
                        source = DjiStubCapabilitySource.DOC_CONFIRMED,
                        api = "MissionControl.waypointMissionOperator.currentState",
                        evidence = "firmware",
                    ),
                ),
            ),
        )
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log
        val probeEvents = log.records
            .filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>()
            .filter { it.code == ConnectionTestRecorder.EVENT_CAPABILITY_PROBE }
        assertEquals(1, probeEvents.size)
        assertTrue(probeEvents[0].message.contains("capprobe:"))
        assertTrue(probeEvents[0].message.contains("VIRTUAL_STICK_AVAILABLE=SUPPORTED/HW_CONFIRMED"))
        assertTrue(probeEvents[0].message.contains("WAYPOINT_1=UNSUPPORTED/DOC_CONFIRMED"))
    }

    @Test
    fun recordsVirtualStickOperationsAsDiagnosticEvents() {
        val recorder = recorder(clock = { 1000L })
        recorder.start()
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStick = VirtualStickUiState(
                    available = false,
                    enabled = false,
                    lastAction = "ENABLE",
                    lastOutcome = "SUCCESS",
                    before = vsState(enabled = false),
                    after = vsState(enabled = true, available = true),
                ),
            ),
        )
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStick = VirtualStickUiState(
                    available = false,
                    enabled = true,
                    lastAction = "DISABLE",
                    lastOutcome = "SUCCESS",
                    before = vsState(enabled = true),
                    after = vsState(enabled = false),
                ),
            ),
        )
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val log = result.log
        val events = log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>()

        val enable = events.single { it.code == ConnectionTestRecorder.EVENT_VS_ENABLE }
        assertTrue(enable.message.contains("vs:ENABLE:SUCCESS"))
        assertTrue(enable.message.contains("before=rc=true:mode=P-GPS:armed=false:flying=false"))
        assertTrue(enable.message.contains("after=rc=true:mode=P-GPS:armed=false:flying=false"))
        assertTrue(enable.message.contains("enabled=true:adv=false"))
        assertTrue(enable.message.contains("code=-:desc=-:anomaly=-:rollback=false"))

        val disable = events.single { it.code == ConnectionTestRecorder.EVENT_VS_DISABLE }
        assertTrue(disable.message.contains("vs:DISABLE:SUCCESS"))
        assertTrue(disable.message.contains("enabled=false"))
    }

    private fun vsState(enabled: Boolean, available: Boolean = false) = DjiStubVirtualStickState(
        rcConnected = true,
        flightMode = "P-GPS",
        isArmed = false,
        isFlying = false,
        gpsStatus = DjiStubGpsStatus.FIXED,
        satelliteCount = 14,
        homePointSet = true,
        available = available,
        enabled = enabled,
        advancedEnabled = false,
        rollPitchControlMode = "VELOCITY",
        yawControlMode = "ANGULAR_VELOCITY",
        verticalControlMode = "VELOCITY",
        coordinateSystem = "GROUND",
    )

    @Test
    fun recordsVirtualStickCommandStreamEvents() {
        val recorder = recorder(clock = { 1000L })
        val modes = "VELOCITY/ANGULAR_VELOCITY/VELOCITY/GROUND"
        recorder.start()
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStickCommand = VirtualStickCommandUiState(status = "CONFIGURING", modes = modes),
            ),
        )
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStickCommand = VirtualStickCommandUiState(
                    status = "STREAMING",
                    modes = modes,
                    sequence = 1,
                    lastOutcome = "SUCCESS",
                    lastAccepted = true,
                    lastPitch = 0f,
                    lastRoll = 0f,
                    lastYaw = 0f,
                    lastVerticalThrottle = 0f,
                ),
            ),
        )
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStickCommand = VirtualStickCommandUiState(
                    status = "EMERGENCY",
                    modes = modes,
                    lastReason = "WATCHDOG_TIMEOUT",
                    disableConfirmed = true,
                ),
            ),
        )
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val events = result.log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>()

        val start = events.single { it.code == ConnectionTestRecorder.EVENT_VS_STREAM_START }
        assertTrue(start.message.contains("vs:start:modes=$modes"))

        val config = events.single { it.code == ConnectionTestRecorder.EVENT_VS_CONFIG }
        assertTrue(config.message.contains("vs:config:modes=$modes"))

        val command = events.single { it.code == ConnectionTestRecorder.EVENT_VS_COMMAND }
        assertTrue(command.message.contains("vs:cmd:seq=1:outcome=SUCCESS"))
        assertTrue(command.message.contains("p=0.00:r=0.00:y=0.00:v=0.00"))

        val watchdog = events.single { it.code == ConnectionTestRecorder.EVENT_VS_WATCHDOG }
        assertTrue(watchdog.message.contains("vs:end:reason=WATCHDOG_TIMEOUT:state=EMERGENCY"))
        assertTrue(watchdog.message.contains("disable=true"))
    }

    @Test
    fun recordsPilotOverrideAsDedicatedEvent() {
        val recorder = recorder(clock = { 1000L })
        recorder.start()
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStickCommand = VirtualStickCommandUiState(status = "STREAMING", modes = "VELOCITY/ANGULAR_VELOCITY/VELOCITY/GROUND"),
            ),
        )
        recorder.onState(
            state(phase = "READY", connection = "CONNECTED").copy(
                virtualStickCommand = VirtualStickCommandUiState(
                    status = "IDLE",
                    lastReason = "PILOT_OVERRIDE",
                    disableConfirmed = true,
                ),
            ),
        )
        recorder.stop()

        val result = M2dLogReader.read(savedBytes!!)
        assertIs<M2dLogResult.Success>(result)
        val events = result.log.records.filterIsInstance<com.map2drone.m2d.log.FlightRecord.Event>()
        val override = events.single { it.code == ConnectionTestRecorder.EVENT_VS_PILOT_OVERRIDE }
        assertTrue(override.message.contains("vs:end:reason=PILOT_OVERRIDE"))
    }
}