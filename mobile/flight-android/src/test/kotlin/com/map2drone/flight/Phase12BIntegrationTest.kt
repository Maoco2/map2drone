package com.map2drone.flight

import com.map2drone.flight.history.FileSystemFlightHistoryRepository
import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.toFlightResult
import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.mission.MissionRepository
import com.map2drone.flight.preflight.PreflightService
import com.map2drone.flight.review.LogIntegrity
import com.map2drone.flight.review.LogReviewService
import com.map2drone.flight.session.FlightSession
import com.map2drone.flight.session.LogSink
import com.map2drone.m2d.sim.SimulatorAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** End-to-end: import → library → preflight → flight → history → log review. */
class Phase12BIntegrationTest {

    @Test
    fun importPreflightFlyRecordReview() = runTest {
        val libraryDir = Files.createTempDirectory("m2dlib").toFile().apply { deleteOnExit() }
        val historyDir = Files.createTempDirectory("m2dhist").toFile().apply { deleteOnExit() }
        val library = FileSystemMissionLibraryRepository(libraryDir)
        val history = FileSystemFlightHistoryRepository(historyDir)

        // 1) Import into the library.
        val raw = TestMissions.envelopeJson(waypointCount = 4)
        val entry = library.import(raw, "corridor.m2d").getOrThrow()
        assertEquals(MissionIntegrity.VALID, entry.integrity)
        assertEquals(4, entry.waypointCount)

        // 2) Preflight with the real simulator.
        val document = MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow()
        val aircraft = SimulatorAdapter(document)
        val telemetry = if (aircraft.connect().isSuccess) aircraft.advance() else null
        val preflight = PreflightService().evaluate(
            integrity = entry.integrity,
            document = document,
            aircraft = aircraft,
            telemetry = telemetry,
            rtk = telemetry?.rtk,
        )
        assertTrue(preflight.canStart, "simulator preflight must pass")

        // 3) Fly the session to completion and capture the log.
        val logFile = historyDir.resolve("flight.m2dlog")
        val saved = LogSink { name, bytes -> logFile.writeBytes(bytes); name }
        val session = FlightSession(
            document = document,
            samplePeriodMs = 100,
            speedOverrideMps = 10.0,
            paceMs = 0,
            logSink = saved,
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
        )
        session.connect()
        session.start()
        val summary = session.state.value.summary
        assertNotNull(summary)
        assertTrue(summary.completed)
        val sessionId = session.sessionIdHex
        assertNotNull(sessionId)
        session.dispose()

        // 4) Record the flight history entry (as FlightViewModel does).
        history.record(
            FlightHistoryEntry(
                sessionId = sessionId,
                lineageId = document.lineageId,
                missionVersion = document.missionVersion,
                missionName = document.name,
                startedAtEpochMs = session.sessionStartedAtMs,
                endedAtEpochMs = System.currentTimeMillis(),
                durationMs = summary.durationMs,
                result = summary.toFlightResult(),
                distanceMeters = summary.distanceFlownMeters,
                photosCaptured = summary.photosCaptured,
                initialBatteryPercent = 100.0,
                finalBatteryPercent = summary.finalBatteryPercent,
                safetyEventsCount = summary.safetyEvents.size,
                logPath = logFile.absolutePath,
            ),
        )
        val recorded = history.get(sessionId)
        assertNotNull(recorded)
        assertEquals(com.map2drone.flight.history.FlightResult.COMPLETED, recorded.result)

        // 5) Review the saved log; the header session id must match the session.
        val review = LogReviewService.review(logFile.readBytes())
        assertEquals(LogIntegrity.VALID, review.integrity)
        assertEquals(sessionId, review.log?.sessionIdHex())
        assertTrue(review.waypointsEntered >= 1)
        assertTrue(review.photosCaptured > 0)
    }
}