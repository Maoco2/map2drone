package com.map2drone.flight

import com.map2drone.flight.mission.MissionRepository
import com.map2drone.flight.session.FlightSession
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.session.lineageBytes
import com.map2drone.m2d.log.M2dLogReader
import com.map2drone.m2d.log.M2dLogResult
import com.map2drone.m2d.mission.MissionPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FlightSessionTest {

    private fun session(
        doc: com.map2drone.m2d.mission.MissionDocument,
        paceMs: Long = 0,
        sink: LogSink = LogSink { _, _ -> "" },
        scope: CoroutineScope,
    ): FlightSession = FlightSession(
        document = doc,
        samplePeriodMs = 100,
        speedOverrideMps = 10.0,
        paceMs = paceMs,
        logSink = sink,
        scope = scope,
    )

    @Test
    fun connectArmsReady() = runTest {
        val doc = MissionRepository.open(TestMissions.envelopeJson(waypointCount = 4)).getOrThrow()
        val s = session(doc, scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        s.connect()
        assertEquals(MissionPhase.READY, s.state.value.phase)
        s.dispose()
    }

    @Test
    fun startCompletesMissionTelemetryProgressAndLog() = runTest {
        val saved = mutableListOf<Pair<String, ByteArray>>()
        val doc = MissionRepository.open(TestMissions.envelopeJson(waypointCount = 4)).getOrThrow()
        val s = session(
            doc,
            sink = LogSink { name, bytes -> saved += name to bytes; name },
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        s.connect()
        s.start()

        val state = s.state.value
        assertEquals(MissionPhase.COMPLETE, state.phase)
        assertEquals(4, state.waypointsEntered)
        assertTrue(state.photosCaptured > 0, "interval/photo events must be captured")
        assertTrue(state.logRecordCount > 0)
        assertTrue(state.telemetry != null)
        assertTrue(state.progressPercent >= 99.0)
        val summary = state.summary
        assertNotNull(summary)
        assertTrue(summary.completed)
        assertTrue(summary.finalBatteryPercent > 0.0)

        // The generated .m2dlog must validate and match the mission lineage.
        assertEquals(1, saved.size)
        val logResult = M2dLogReader.read(saved[0].second)
        assertIs<M2dLogResult.Success>(logResult)
        val log = logResult.log
        assertEquals(1, log.missionVersion)
        val expectedLineageHex = lineageBytes(doc.lineageId)
            .joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
        assertEquals(expectedLineageHex, log.lineageIdHex())
        assertTrue(log.recordCount >= 10, "log must contain telemetry+commands+events")
        assertTrue(log.records.any { it is com.map2drone.m2d.log.FlightRecord.Photo })
        s.dispose()
    }

    @Test
    fun pauseAndResumeToggleFlight() = runTest {
        val doc = MissionRepository.open(TestMissions.envelopeJson(waypointCount = 6)).getOrThrow()
        // paceMs = 100 (virtual clock) keeps the mission in-flight so pause/resume can be observed.
        val s = session(doc, paceMs = 100, scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        s.connect()
        s.start()
        assertEquals(MissionPhase.ACTIVE, s.state.value.phase)

        s.pause()
        assertEquals(MissionPhase.PAUSE, s.state.value.phase)

        s.resume()
        assertEquals(MissionPhase.ACTIVE, s.state.value.phase)
        s.dispose()
    }

    @Test
    fun abortEndsWithAbortedSummary() = runTest {
        val doc = MissionRepository.open(TestMissions.envelopeJson(waypointCount = 4)).getOrThrow()
        // paceMs keeps the mission in-flight so the operator abort can be observed.
        val s = session(doc, paceMs = 100, scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        s.connect()
        s.start()
        s.abort("test abort")
        assertEquals(MissionPhase.ABORTED, s.state.value.phase)
        val summary = s.state.value.summary
        assertNotNull(summary)
        assertTrue(summary.aborted)
        assertEquals("test abort", summary.reason)
        s.dispose()
    }

    @Test
    fun safetyAbortHaltsMissionWhenOutOfRange() = runTest {
        // Waypoints ~7 km apart: DistanceFromHomeRule (default max 5 km) aborts.
        val doc = MissionRepository.open(
            TestMissions.envelopeJson(waypointCount = 3, spacingDeg = 0.08),
        ).getOrThrow()
        val s = session(doc, scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        s.connect()
        s.start()

        val state = s.state.value
        assertTrue(state.ended, "safety abort must end the session")
        val summary = state.summary
        assertNotNull(summary)
        assertTrue(summary.aborted)
        assertTrue(summary.safetyEvents.any { it.contains("beyond max distance") })
        assertEquals(com.map2drone.m2d.safety.SafetyState.ABORT, state.safetyState)
        s.dispose()
    }

    @Test
    fun rthRoutesThroughControllerAndPausesNavigation() = runTest {
        val doc = MissionRepository.open(TestMissions.envelopeJson(waypointCount = 4)).getOrThrow()
        val s = session(doc, paceMs = 100, scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        s.connect()
        s.start()
        s.rth()
        // RTL is a user command via the FlightController; mission navigation pauses.
        assertEquals(MissionPhase.PAUSE, s.state.value.phase)
        s.dispose()
    }
}