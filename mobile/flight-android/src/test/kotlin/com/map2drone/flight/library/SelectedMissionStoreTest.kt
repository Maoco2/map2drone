package com.map2drone.flight.library

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Fase 14C — selected mission persistence (plain file, survives restart). */
class SelectedMissionStoreTest {

    private fun tempFile(): File =
        Files.createTempDirectory("sel-store-test").resolve("selected-mission.txt").toFile()

    @Test
    fun `empty store returns null`() {
        assertNull(FileSelectedMissionStore(tempFile()).get())
    }

    @Test
    fun `set then get returns the id`() {
        val store = FileSelectedMissionStore(tempFile())
        store.set("mission-1")
        assertEquals("mission-1", store.get())
    }

    @Test
    fun `selection persists across store instances`() {
        val file = tempFile()
        FileSelectedMissionStore(file).set("mission-9")
        assertEquals("mission-9", FileSelectedMissionStore(file).get())
    }

    @Test
    fun `clear removes the selection`() {
        val store = FileSelectedMissionStore(tempFile())
        store.set("mission-1")
        store.clear()
        assertNull(store.get())
    }

    @Test
    fun `whitespace-only selection is treated as empty`() {
        val file = tempFile()
        file.writeText("   \n")
        assertNull(FileSelectedMissionStore(file).get())
    }
}
