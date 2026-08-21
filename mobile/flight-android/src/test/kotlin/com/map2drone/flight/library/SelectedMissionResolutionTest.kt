package com.map2drone.flight.library

import com.map2drone.flight.TestMissions
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Fase 14C — selected mission resolution against the real library. */
class SelectedMissionResolutionTest {

    private fun repo(): FileSystemMissionLibraryRepository =
        FileSystemMissionLibraryRepository(Files.createTempDirectory("sel-resolve-test").toFile())

    @Test
    fun `null id resolves to null`() {
        assertNull(resolveSelectedMission(repo(), null))
    }

    @Test
    fun `missing id resolves to null`() {
        assertNull(resolveSelectedMission(repo(), "does-not-exist"))
    }

    @Test
    fun `existing mission resolves and deleted mission resolves to null`() = runTest {
        val repository = repo()
        val entry = repository.import(TestMissions.envelopeJson(), "corridor.m2d").getOrThrow()

        val summary = resolveSelectedMission(repository, entry.id)
        assertNotNull(summary)
        assertNotNull(summary.distanceMeters)
        assertNotNull(summary.durationSeconds)

        repository.remove(entry.id)
        assertNull(resolveSelectedMission(repository, entry.id))
    }
}
