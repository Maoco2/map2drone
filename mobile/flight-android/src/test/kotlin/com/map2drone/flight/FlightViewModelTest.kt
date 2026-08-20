package com.map2drone.flight

import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.FlightHistoryRepository
import com.map2drone.flight.preflight.PreflightResult
import com.map2drone.flight.session.LogSink
import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.format.M2dWriter
import com.map2drone.m2d.mission.MissionPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FlightViewModelTest {

    private class FakeHistory : FlightHistoryRepository {
        val recorded = mutableListOf<FlightHistoryEntry>()
        override suspend fun record(entry: FlightHistoryEntry) { recorded += entry }
        override fun list(): List<FlightHistoryEntry> = recorded
        override fun get(sessionId: String): FlightHistoryEntry? = recorded.firstOrNull { it.sessionId == sessionId }
    }

    /** Passing preflight, as the app only reaches Flight with canStart == true. */
    private val passingPreflight = PreflightResult(checks = emptyList(), canStart = true, warnings = emptyList())

    private fun viewModel(
        raw: String,
        scope: CoroutineScope,
    ): FlightViewModel = FlightViewModel(
        missionSource = MissionSource { Result.success(raw) },
        logSink = LogSink { _, _ -> "" },
        history = FakeHistory(),
        coroutineScope = scope,
    )

    @Test
    fun openMissionLoadsMissionAndConnectsSimulator() = runTest {
        val vm = viewModel(TestMissions.envelopeJson(waypointCount = 5), CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        vm.openMission("content://test/mission.m2d", passingPreflight)

        val state = vm.state.value
        assertTrue(state.missionLoaded)
        assertEquals("Corridor 12A", state.missionName)
        assertEquals(5, state.waypointCount)
        assertEquals(5, state.waypoints.size)
        assertEquals(AircraftType.SIMULATOR, state.aircraftType)
        assertEquals(MissionPhase.READY, state.session.phase)
        assertNotNull(state.home)
        assertTrue(state.capabilities != null && state.capabilities.supportsMissionExecution)
    }

    @Test
    fun checksumErrorIsReflected() = runTest {
        val tampered = TestMissions.envelope(waypointCount = 3).copy(sha256 = "0".repeat(64))
        val vm = viewModel(M2dWriter.serialize(tampered), CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        vm.openMission("content://test/mission.m2d", passingPreflight)

        val state = vm.state.value
        assertFalse(state.missionLoaded)
        assertNotNull(state.error)
        assertTrue(state.error!!.contains("sha256 mismatch"))
    }

    @Test
    fun unreadableSourceIsReflected() = runTest {
        val vm = FlightViewModel(
            missionSource = MissionSource { Result.failure(IllegalStateException("read failed")) },
            logSink = LogSink { _, _ -> "" },
            history = FakeHistory(),
            coroutineScope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        vm.openMission("content://test/mission.m2d", passingPreflight)
        assertFalse(vm.state.value.missionLoaded)
        assertEquals("read failed", vm.state.value.error)
    }

    @Test
    fun startWithoutPreflightIsGated() = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel(TestMissions.envelopeJson(waypointCount = 8), scope)
        vm.openMission("content://test/mission.m2d") // no preflight → cannot start
        testScheduler.runCurrent()

        vm.start()
        // START rule: without a passing preflight the engine must not run.
        assertEquals(MissionPhase.READY, vm.state.value.session.phase)
        assertFalse(vm.state.value.canStart)
    }

    @Test
    fun startPauseResumeAbortViaIntents() = runTest {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val vm = viewModel(TestMissions.envelopeJson(waypointCount = 8), scope)
        vm.openMission("content://test/mission.m2d", passingPreflight)
        testScheduler.runCurrent()

        vm.start()
        assertEquals(MissionPhase.ACTIVE, vm.state.value.session.phase)
        assertTrue(vm.state.value.session.telemetry != null, "telemetry must be published")

        vm.pause()
        assertEquals(MissionPhase.PAUSE, vm.state.value.session.phase)

        vm.resume()
        assertEquals(MissionPhase.ACTIVE, vm.state.value.session.phase)

        vm.abort()
        assertEquals(MissionPhase.ABORTED, vm.state.value.session.phase)
        val summary = vm.state.value.session.summary
        assertTrue(summary != null && summary.aborted)
    }

    @Test
    fun completedFlightRecordsHistoryOnce() = runTest {
        val history = FakeHistory()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val vm = FlightViewModel(
            missionSource = MissionSource { Result.success(TestMissions.envelopeJson(waypointCount = 4)) },
            logSink = LogSink { name, bytes -> name },
            history = history,
            coroutineScope = scope,
        )
        vm.openMission("content://test/mission.m2d", passingPreflight)
        vm.start()
        testScheduler.advanceUntilIdle()

        assertEquals(1, history.recorded.size)
        val entry = history.recorded.first()
        assertEquals(com.map2drone.flight.history.FlightResult.COMPLETED, entry.result)
        assertEquals(vm.state.value.sessionId, entry.sessionId)
        assertEquals(entry.sessionId, vm.state.value.historySaved)
        assertTrue(entry.distanceMeters > 0.0)
        assertTrue(entry.photosCaptured > 0)
    }

    @Test
    fun capabilitiesAreDeclaredGenerically() {
        val simCapabilities = AircraftCapabilities.SIMULATOR
        assertTrue(simCapabilities.supportsMissionExecution)
        assertTrue(simCapabilities.supportsRtk)
        assertTrue(simCapabilities.supportsTimeIntervalCapture)
        // No vendor hardcoding: max limits are open for the simulator.
        assertEquals(null, simCapabilities.maxWaypointCount)
    }
}