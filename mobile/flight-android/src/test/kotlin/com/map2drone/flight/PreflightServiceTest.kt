package com.map2drone.flight

import com.map2drone.flight.preflight.CheckStatus
import com.map2drone.flight.preflight.PreflightService
import com.map2drone.flight.mission.MissionRepository
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.m2d.aircraft.AircraftAdapter
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftEvent
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.aircraft.TelemetrySnapshot
import com.map2drone.m2d.flight.AircraftCommand
import com.map2drone.m2d.rtk.RtkSnapshot
import com.map2drone.m2d.rtk.RtkStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreflightServiceTest {

    private val service = PreflightService()

    private fun document() =
        MissionRepository.open(TestMissions.envelopeJson(waypointCount = 4)).getOrThrow()

    private fun telemetry(battery: Double = 50.0, gps: GpsStatus = GpsStatus.RTK_FIXED) =
        TelemetrySnapshot(
            timestampMs = 0,
            latitude = 37.10,
            longitude = -3.60,
            altitudeMslMeters = 100.0,
            headingDeg = 90.0,
            groundSpeedMps = 0.0,
            batteryPercent = battery,
            gpsStatus = gps,
            rtk = RtkSnapshot(RtkStatus.RTK_FIXED),
            isArmed = false,
            mode = "READY",
        )

    private class FakeAircraft(
        override val capabilities: AircraftCapabilities = AircraftCapabilities(
            supportsMissionExecution = true,
            supportsRtk = true,
        ),
    ) : AircraftAdapter {
        override val type: AircraftType = AircraftType.FUTURE
        var connectResult: Result<Unit> = Result.success(Unit)
        override suspend fun connect(): Result<Unit> = connectResult
        override suspend fun disconnect() {}
        override val telemetry: Flow<TelemetrySnapshot> = emptyFlow()
        override val events: Flow<AircraftEvent> = emptyFlow()
        override suspend fun command(cmd: AircraftCommand): Result<Unit> = Result.success(Unit)
        override fun supports(cmd: AircraftCommand): Boolean = true
    }

    @Test
    fun healthyMissionPassesAndAllowsStart() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(),
            telemetry = telemetry(),
        )
        assertTrue(result.canStart, "healthy simulator flight must pass preflight")
        assertTrue(result.checks.all { it.status == CheckStatus.PASS })
    }

    @Test
    fun invalidMissionBlocksStart() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.CHECKSUM_ERROR,
            document = document(),
            aircraft = FakeAircraft(),
            telemetry = telemetry(),
        )
        assertFalse(result.canStart)
        assertTrue(result.check("mission")?.status == CheckStatus.FAIL)
    }

    @Test
    fun aircraftWithoutMissionSupportBlocksStart() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(capabilities = AircraftCapabilities.NONE),
            telemetry = telemetry(),
        )
        assertFalse(result.canStart)
        assertTrue(result.check("aircraft")?.status == CheckStatus.FAIL)
    }

    @Test
    fun batteryBelowSafetyMinimumBlocksStart() = runTest {
        // 12% < SafetyEngine min (15) → CRITICAL in-flight → START must be blocked.
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(),
            telemetry = telemetry(battery = 12.0),
        )
        assertTrue(result.check("battery")?.status == CheckStatus.FAIL)
        assertFalse(result.canStart)
    }

    @Test
    fun criticalBatteryBlocksStart() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(),
            telemetry = telemetry(battery = 5.0),
        )
        assertTrue(result.check("battery")?.status == CheckStatus.FAIL)
        assertFalse(result.canStart)
    }

    @Test
    fun noTelemetryBlocksStart() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(),
            telemetry = null,
        )
        assertFalse(result.canStart, "missing telemetry must block (GPS FAIL)")
        assertTrue(result.check("gps")?.status == CheckStatus.FAIL)
    }

    @Test
    fun rtkNotApplicableWhenUnsupported() = runTest {
        val result = service.evaluate(
            integrity = MissionIntegrity.VALID,
            document = document(),
            aircraft = FakeAircraft(capabilities = AircraftCapabilities(supportsMissionExecution = true)),
            telemetry = telemetry(),
        )
        assertTrue(result.check("rtk")?.status == CheckStatus.NOT_APPLICABLE)
        assertTrue(result.canStart)
    }
}