package com.map2drone.flight

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.map2drone.flight.history.FileSystemFlightHistoryRepository
import com.map2drone.flight.history.FlightHistoryViewModel
import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.library.MissionDetailViewModel
import com.map2drone.flight.library.MissionLibraryViewModel
import com.map2drone.flight.nav.AppScreen
import com.map2drone.flight.nav.AppViewModel
import com.map2drone.flight.preflight.PreflightViewModel
import com.map2drone.flight.review.FlightReviewViewModel
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.ui.FlightCallbacks
import com.map2drone.flight.ui.FlightHistoryScreen
import com.map2drone.flight.ui.FlightReviewScreen
import com.map2drone.flight.ui.FlightScreen
import com.map2drone.flight.ui.LibraryScreen
import com.map2drone.flight.ui.MissionDetailScreen
import com.map2drone.flight.ui.PreflightScreen
import com.map2drone.flight.ui.theme.Map2DroneFlightTheme
import java.io.File

class MainActivity : ComponentActivity() {

    private val library by lazy { FileSystemMissionLibraryRepository(File(filesDir, "library")) }
    private val history by lazy { FileSystemFlightHistoryRepository(File(filesDir, "history")) }

    /** Reads a stored ``.m2d`` from the local mission library by id. */
    private val missionSource = MissionSource { id -> library.readMissionRaw(id) }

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
                val appViewModel: AppViewModel = viewModel()
                val screen by appViewModel.navigator.current.collectAsStateWithLifecycle()
                val nav = appViewModel.navigator

                when (val s = screen) {
                    AppScreen.Library -> LibraryRoute(nav = nav)
                    is AppScreen.MissionDetail -> MissionDetailRoute(s.missionId, nav)
                    is AppScreen.Preflight -> PreflightRoute(s.missionId, nav)
                    is AppScreen.Flight -> FlightRoute(s.missionId, s.preflight, nav)
                    AppScreen.History -> HistoryRoute(nav)
                    is AppScreen.Review -> ReviewRoute(s.sessionId, nav)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun LibraryRoute(nav: com.map2drone.flight.nav.AppNavigator) {
        val vm: MissionLibraryViewModel = viewModel(
            factory = viewModelFactory { initializer { MissionLibraryViewModel(library) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { vm.refresh() }

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                val raw = runCatching {
                    val resolver = applicationContext.contentResolver
                    resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
                if (raw != null) {
                    vm.import(raw, uri.lastPathSegment ?: uri.toString()) { entry ->
                        nav.go(AppScreen.MissionDetail(entry.id))
                    }
                }
            }
        }

        LibraryScreen(
            state = state,
            onBack = nav::back,
            onPickMission = { picker.launch(arrayOf("*/*")) },
            onImport = { raw, name -> vm.import(raw, name) { entry -> nav.go(AppScreen.MissionDetail(entry.id)) } },
            onOpen = { id -> nav.go(AppScreen.MissionDetail(id)) },
            onRemove = vm::remove,
            onHistory = { nav.go(AppScreen.History) },
        )
    }

    @androidx.compose.runtime.Composable
    private fun MissionDetailRoute(missionId: String, nav: com.map2drone.flight.nav.AppNavigator) {
        val vm: MissionDetailViewModel = viewModel(
            factory = viewModelFactory { initializer { MissionDetailViewModel(library) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(missionId) { vm.load(missionId) }

        MissionDetailScreen(
            detail = state,
            onBack = nav::back,
            onPreflight = { nav.go(AppScreen.Preflight(missionId)) },
            onRemove = {
                library.remove(missionId)
                nav.go(AppScreen.Library)
            },
        )
    }

    @androidx.compose.runtime.Composable
    private fun PreflightRoute(missionId: String, nav: com.map2drone.flight.nav.AppNavigator) {
        val vm: PreflightViewModel = viewModel(
            factory = viewModelFactory { initializer { PreflightViewModel(library) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(missionId) { vm.run(missionId) }

        PreflightScreen(
            state = state,
            onBack = nav::back,
            onRun = { vm.run(missionId) },
            onStart = { state.result?.let { nav.go(AppScreen.Flight(missionId, it)) } },
        )
    }

    @androidx.compose.runtime.Composable
    private fun FlightRoute(
        missionId: String,
        preflight: com.map2drone.flight.preflight.PreflightResult,
        nav: com.map2drone.flight.nav.AppNavigator,
    ) {
        val vm: FlightViewModel = viewModel(
            factory = viewModelFactory { initializer { FlightViewModel(missionSource, logSink, history) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(missionId) { vm.openMission(missionId, preflight) }

        FlightScreen(
            state = state,
            onOpenMission = nav::back,
            onBack = nav::back,
            onDismissError = vm::dismissError,
            callbacks = FlightCallbacks(
                onStart = vm::start,
                onPause = vm::pause,
                onResume = vm::resume,
                onAbort = vm::abort,
                onRth = vm::rth,
            ),
        )
    }

    @androidx.compose.runtime.Composable
    private fun HistoryRoute(nav: com.map2drone.flight.nav.AppNavigator) {
        val vm: FlightHistoryViewModel = viewModel(
            factory = viewModelFactory { initializer { FlightHistoryViewModel(history) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { vm.refresh() }

        FlightHistoryScreen(
            entries = state,
            onBack = nav::back,
            onOpen = { sessionId -> nav.go(AppScreen.Review(sessionId)) },
        )
    }

    @androidx.compose.runtime.Composable
    private fun ReviewRoute(sessionId: String, nav: com.map2drone.flight.nav.AppNavigator) {
        val vm: FlightReviewViewModel = viewModel(
            factory = viewModelFactory { initializer { FlightReviewViewModel(history, logFileReader) } },
        )
        val state by vm.state.collectAsStateWithLifecycle()
        LaunchedEffect(sessionId) { vm.load(sessionId) }

        FlightReviewScreen(
            summary = state,
            onBack = nav::back,
        )
    }
}