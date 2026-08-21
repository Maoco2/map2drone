package com.map2drone.flight.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Fase 14B.2 — mission summary degrades gracefully and never invents values. */
class MissionSummaryTest {

    private fun entry() = LibraryEntry(
        id = "id-1",
        fileName = "m.m2d",
        name = "North Quarry",
        lineageId = "lineage",
        missionVersion = 1,
        producer = "map2drone",
        missionType = "grid",
        waypointCount = 3,
        integrity = MissionIntegrity.VALID,
        importedAtEpochMs = 123L,
    )

    @Test
    fun `null raw yields a summary with only index metadata`() {
        val summary = buildMissionSummary(entry(), null)
        assertEquals(entry().id, summary.entry.id)
        assertNull(summary.distanceMeters)
        assertNull(summary.durationSeconds)
        assertNull(summary.altitudeMeters)
        assertNull(summary.gsdCm)
    }

    @Test
    fun `invalid raw degrades to a summary with null metrics`() {
        val summary = buildMissionSummary(entry(), "not a valid m2d")
        assertNull(summary.distanceMeters)
        assertNull(summary.gsdCm)
        assertNull(summary.droneName)
    }
}
