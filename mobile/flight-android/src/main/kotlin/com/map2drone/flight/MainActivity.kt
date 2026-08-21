package com.map2drone.flight

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.map2drone.flight.history.FileSystemFlightHistoryRepository
import com.map2drone.flight.library.FileSelectedMissionStore
import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.live.AircraftLiveStateStore
import com.map2drone.flight.platform.FlightPlatform
import com.map2drone.flight.platform.PlatformProviderImpl
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.ui.Map2DroneApp
import com.map2drone.flight.ui.theme.Map2DroneFlightTheme
import java.io.File

/**
 * Fase 14B — thin Android host. Wires repositories, the DJI platform (lazily)
 * and logging, then delegates all UI/navigation to [Map2DroneApp].
 */
class MainActivity : ComponentActivity() {

    private val library by lazy { FileSystemMissionLibraryRepository(File(filesDir, "library")) }
    private val history by lazy { FileSystemFlightHistoryRepository(File(filesDir, "history")) }
    private val selectedMissionStore by lazy { FileSelectedMissionStore(File(filesDir, "selected-mission.txt")) }
    /** Fase 14E — empty live-state source; a future DJI/MSDK adapter pushes into it. */
    private val liveStateProvider by lazy { AircraftLiveStateStore() }

    /** Build-selected aircraft platform (simulator or MSDK V4), created on first use. */
    private var platform: FlightPlatform? = null
    private val platformRef: FlightPlatform
        get() = platform ?: PlatformProviderImpl.create(applicationContext).also {
            platform = it
            it.initialize(applicationContext)
        }

    /** Persists finished ``.m2dlog`` files under app files (flight-logs/). */
    private val logSink = LogSink { name, bytes ->
        val dir = File(filesDir, "flight-logs").apply { mkdirs() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        file.absolutePath
    }

    private val logFileReader: (String) -> ByteArray? = { path ->
        runCatching { File(path).readBytes() }.getOrNull()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Map2DroneFlightTheme {
                Map2DroneApp(
                    library = library,
                    history = history,
                    selectedMissionStore = selectedMissionStore,
                    liveStateProvider = liveStateProvider,
                    logSink = logSink,
                    logFileReader = logFileReader,
                    platform = { platformRef },
                )
            }
        }
    }

    override fun onDestroy() {
        platform?.dispose()
        super.onDestroy()
    }
}
