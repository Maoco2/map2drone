package com.map2drone.flight

import com.map2drone.flight.history.FileSystemFlightHistoryRepository
import com.map2drone.flight.history.FlightHistoryEntry
import com.map2drone.flight.history.FlightResult
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlightHistoryRepositoryTest {

    private fun entry(sessionId: String, endedAt: Long) = FlightHistoryEntry(
        sessionId = sessionId,
        lineageId = "m-12a",
        missionVersion = 1,
        missionName = "Corridor 12A",
        startedAtEpochMs = endedAt - 60_000,
        endedAtEpochMs = endedAt,
        durationMs = 60_000,
        result = FlightResult.COMPLETED,
        distanceMeters = 1000.0,
        photosCaptured = 20,
        initialBatteryPercent = 100.0,
        finalBatteryPercent = 92.0,
        safetyEventsCount = 0,
        logPath = "C:\\logs\\a.m2dlog",
    )

    @Test
    fun recordListGetPersist() = runTest {
        val dir = Files.createTempDirectory("m2dhist").toFile().apply { deleteOnExit() }
        val repo = FileSystemFlightHistoryRepository(dir)
        repo.record(entry("s1", 1_000))
        repo.record(entry("s2", 2_000))

        assertEquals(listOf("s2", "s1"), repo.list().map { it.sessionId })
        assertNotNull(repo.get("s1"))
        assertNull(repo.get("nope"))

        val reopened = FileSystemFlightHistoryRepository(dir)
        assertEquals(2, reopened.list().size)
    }

    @Test
    fun reRecordReplacesSameSession() = runTest {
        val dir = Files.createTempDirectory("m2dhist2").toFile().apply { deleteOnExit() }
        val repo = FileSystemFlightHistoryRepository(dir)
        repo.record(entry("s1", 1_000))
        repo.record(entry("s1", 5_000))
        assertEquals(1, repo.list().size)
        assertEquals(5_000, repo.get("s1")?.endedAtEpochMs)
    }

    @Test
    fun corruptIndexDegradesToEmptyWithoutCrash() = runTest {
        val dir = Files.createTempDirectory("m2dhist3").toFile().apply { deleteOnExit() }
        dir.resolve("flight-history.json").writeText("{ not json !!")
        val repo = FileSystemFlightHistoryRepository(dir)
        assertTrue(repo.list().isEmpty())
        // Recording still works after a corrupt index.
        repo.record(entry("s1", 1_000))
        assertEquals(1, repo.list().size)
    }

    @Test
    fun missingIndexIsTolerated() {
        val dir = Files.createTempDirectory("m2dhist4").toFile().apply { deleteOnExit() }
        val repo = FileSystemFlightHistoryRepository(dir)
        assertTrue(repo.list().isEmpty())
        assertNull(repo.get("nope"))
    }
}