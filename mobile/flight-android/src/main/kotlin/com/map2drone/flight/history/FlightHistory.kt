package com.map2drone.flight.history

import com.map2drone.flight.session.FlightSummary
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Final result of a flight session (FAILED is reserved for future real-flight). */
enum class FlightResult {
    COMPLETED,
    ABORTED,
    FAILED,
    UNKNOWN,
}

/** Maps a persisted [FlightSummary] to the history vocabulary without inventing states. */
fun FlightSummary.toFlightResult(): FlightResult = when {
    completed -> FlightResult.COMPLETED
    aborted -> FlightResult.ABORTED
    else -> FlightResult.UNKNOWN
}

/** One recorded flight session (lightweight; the heavy data lives in the ``.m2dlog``). */
@Serializable
data class FlightHistoryEntry(
    val sessionId: String,
    val lineageId: String,
    val missionVersion: Int,
    val missionName: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val durationMs: Long,
    val result: FlightResult,
    val distanceMeters: Double,
    val photosCaptured: Int,
    val initialBatteryPercent: Double,
    val finalBatteryPercent: Double,
    val safetyEventsCount: Int,
    val logPath: String?,
)

/** Local flight history: plain filesystem + JSON index, no database. */
interface FlightHistoryRepository {
    suspend fun record(entry: FlightHistoryEntry)
    fun list(): List<FlightHistoryEntry>
    fun get(sessionId: String): FlightHistoryEntry?
}

class FileSystemFlightHistoryRepository(private val rootDir: File) : FlightHistoryRepository {

    private val indexFile = File(rootDir, "flight-history.json")
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(FlightHistoryEntry.serializer())

    override suspend fun record(entry: FlightHistoryEntry) {
        // Local storage must never crash the app: silent no-op on IO errors.
        runCatching {
            synchronized(lock) {
                saveInternal(loadInternal().filterNot { it.sessionId == entry.sessionId } + entry)
            }
        }
    }

    override fun list(): List<FlightHistoryEntry> =
        synchronized(lock) { loadInternal().sortedByDescending { it.endedAtEpochMs } }

    override fun get(sessionId: String): FlightHistoryEntry? =
        synchronized(lock) { loadInternal().firstOrNull { it.sessionId == sessionId } }

    private fun loadInternal(): List<FlightHistoryEntry> {
        if (!indexFile.exists()) return emptyList()
        // Tolerant to empty/corrupt index: never crashes, degrades to empty history.
        return runCatching { json.decodeFromString(serializer, indexFile.readText()) }.getOrDefault(emptyList())
    }

    private fun saveInternal(entries: List<FlightHistoryEntry>) {
        runCatching { indexFile.writeText(json.encodeToString(serializer, entries)) }
    }
}