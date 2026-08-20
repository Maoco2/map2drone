package com.map2drone.flight.library

import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.mission.MissionDocument
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

/**
 * Local, lightweight mission library. Storage is the plain filesystem (no
 * database): one ``.m2d`` file per entry plus a JSON index. Suitable for
 * mid-range Android devices; no cloud, no sync, no backend.
 */
interface MissionLibraryRepository {
    /** Validates and stores raw ``.m2d`` text; returns the new library entry. */
    suspend fun import(raw: String, sourceName: String): Result<LibraryEntry>
    fun list(): List<LibraryEntry>
    fun get(id: String): LibraryEntry?
    fun has(id: String): Boolean
    fun recent(limit: Int = 5): List<LibraryEntry>
    fun remove(id: String)
    fun markOpened(id: String)
    fun readMissionRaw(id: String): Result<String>
}

class FileSystemMissionLibraryRepository(private val rootDir: File) : MissionLibraryRepository {

    private val missionsDir = File(rootDir, "missions").apply { mkdirs() }
    private val indexFile = File(rootDir, "mission-library.json")
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(LibraryEntry.serializer())

    override suspend fun import(raw: String, sourceName: String): Result<LibraryEntry> {
        val parsed = M2dReader.read(raw)
        val envelope = (parsed as? M2dReadResult.Success)?.envelope
        val document = envelope?.let { MissionDocument.fromEnvelope(it).getOrNull() }
        // A checksum-valid payload that cannot be interpreted is a real invalid
        // mission: it must never reach Preflight/START.
        val integrity = if (classifyIntegrity(raw) == MissionIntegrity.VALID && document == null) {
            MissionIntegrity.INVALID
        } else {
            classifyIntegrity(raw)
        }
        val entry = LibraryEntry(
            id = UUID.randomUUID().toString(),
            fileName = sourceName,
            name = document?.name ?: envelope?.let { probeName(it) } ?: sourceName,
            lineageId = envelope?.mission?.lineageId ?: "",
            missionVersion = envelope?.mission?.version ?: 0,
            producer = envelope?.mission?.producer ?: "",
            missionType = document?.missionType ?: "",
            waypointCount = document?.waypoints?.size ?: 0,
            integrity = integrity,
            importedAtEpochMs = System.currentTimeMillis(),
        )
        // Local storage must never crash the app: any IO error is a Result.failure.
        return runCatching {
            File(missionsDir, "${entry.id}.m2d").writeText(raw)
            synchronized(lock) {
                saveInternal(loadInternal() + entry)
            }
        }.map { entry }
    }

    override fun list(): List<LibraryEntry> = synchronized(lock) { loadInternal() }

    override fun get(id: String): LibraryEntry? = synchronized(lock) { loadInternal().firstOrNull { it.id == id } }

    override fun has(id: String): Boolean = get(id) != null

    override fun recent(limit: Int): List<LibraryEntry> =
        list()
            .sortedByDescending { it.lastOpenedAtEpochMs ?: it.importedAtEpochMs }
            .take(limit)

    override fun remove(id: String) {
        runCatching {
            synchronized(lock) {
                saveInternal(loadInternal().filterNot { it.id == id })
            }
            File(missionsDir, "$id.m2d").delete()
        }
    }

    override fun markOpened(id: String) {
        runCatching {
            synchronized(lock) {
                val updated = loadInternal().map {
                    if (it.id == id) it.copy(lastOpenedAtEpochMs = System.currentTimeMillis()) else it
                }
                saveInternal(updated)
            }
        }
    }

    override fun readMissionRaw(id: String): Result<String> = runCatching {
        File(missionsDir, "$id.m2d").readText()
    }

    private fun loadInternal(): List<LibraryEntry> {
        if (!indexFile.exists()) return emptyList()
        // Tolerant to empty/corrupt index: never crashes, degrades to empty library.
        return runCatching { json.decodeFromString(serializer, indexFile.readText()) }.getOrDefault(emptyList())
    }

    private fun saveInternal(entries: List<LibraryEntry>) {
        runCatching { indexFile.writeText(json.encodeToString(serializer, entries)) }
    }

    private fun probeName(envelope: M2dEnvelope): String {
        val root = runCatching { envelope.payload.jsonObject }.getOrNull() ?: return ""
        return root["name"]?.jsonPrimitive?.contentOrNull ?: ""
    }
}