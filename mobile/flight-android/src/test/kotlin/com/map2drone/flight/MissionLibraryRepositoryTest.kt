package com.map2drone.flight

import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.library.MissionIntegrity
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MissionLibraryRepositoryTest {

    private fun tempDir(): java.io.File =
        Files.createTempDirectory("m2dlib").toFile().apply { deleteOnExit() }

    @Test
    fun importStoresValidEntryAndPersists() = runTest {
        val dir = tempDir()
        val repo = FileSystemMissionLibraryRepository(dir)
        val entry = repo.import(TestMissions.envelopeJson(waypointCount = 5), "sample.m2d").getOrThrow()

        assertEquals(MissionIntegrity.VALID, entry.integrity)
        assertEquals(5, entry.waypointCount)
        assertEquals("m-12a", entry.lineageId)
        assertTrue(repo.has(entry.id))
        assertEquals(1, repo.list().size)
        assertNotNull(repo.readMissionRaw(entry.id).getOrNull())

        // A second instance on the same directory sees the persisted index.
        val reopened = FileSystemMissionLibraryRepository(dir)
        assertEquals(1, reopened.list().size)
        assertEquals(entry.id, reopened.list().first().id)
    }

    @Test
    fun invalidMissionIsKeptButFlagged() = runTest {
        val dir = tempDir()
        val repo = FileSystemMissionLibraryRepository(dir)
        val tampered = TestMissions.envelopeJson().replace("Corridor 12A", "Corridor 12B")
        val entry = repo.import(tampered, "bad.m2d").getOrThrow()
        assertEquals(MissionIntegrity.CHECKSUM_ERROR, entry.integrity)
        assertEquals(1, repo.list().size)
    }

    @Test
    fun recentsRespectLastOpenedThenImported() = runTest {
        val dir = tempDir()
        val repo = FileSystemMissionLibraryRepository(dir)
        val a = repo.import(TestMissions.envelopeJson(name = "Mission A"), "a.m2d").getOrThrow()
        val b = repo.import(TestMissions.envelopeJson(name = "Mission B"), "b.m2d").getOrThrow()
        assertEquals(listOf(b.id, a.id), repo.recent().map { it.id })

        repo.markOpened(a.id)
        assertEquals(listOf(a.id, b.id), repo.recent().map { it.id })
    }

    @Test
    fun removeDeletesIndexAndFile() = runTest {
        val dir = tempDir()
        val repo = FileSystemMissionLibraryRepository(dir)
        val entry = repo.import(TestMissions.envelopeJson(), "a.m2d").getOrThrow()
        repo.remove(entry.id)
        assertFalse(repo.has(entry.id))
        assertNull(repo.get(entry.id))
        assertEquals(0, repo.list().size)
    }

    @Test
    fun missingIndexIsTolerated() {
        val dir = tempDir()
        val repo = FileSystemMissionLibraryRepository(dir)
        assertTrue(repo.list().isEmpty())
        assertTrue(repo.recent().isEmpty())
    }

    @Test
    fun emptyIndexIsTolerated() {
        val dir = tempDir()
        java.io.File(dir, "mission-library.json").writeText("")
        val repo = FileSystemMissionLibraryRepository(dir)
        assertTrue(repo.list().isEmpty())
    }

    @Test
    fun corruptIndexDegradesToEmptyWithoutCrash() = runTest {
        val dir = tempDir()
        java.io.File(dir, "mission-library.json").writeText("{ not json !!")
        val repo = FileSystemMissionLibraryRepository(dir)
        assertTrue(repo.list().isEmpty())
        // A new import still works after a corrupt index.
        val entry = repo.import(TestMissions.envelopeJson(), "ok.m2d").getOrThrow()
        assertEquals(1, repo.list().size)
        assertTrue(repo.has(entry.id))
    }
}