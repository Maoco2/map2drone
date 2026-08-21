package com.map2drone.flight.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.map2drone.flight.history.FlightHistoryRepository
import com.map2drone.flight.history.FlightHistoryViewModel
import com.map2drone.flight.library.MissionDetailViewModel
import com.map2drone.flight.library.MissionLibraryRepository
import com.map2drone.flight.library.MissionLibraryViewModel
import com.map2drone.flight.live.AircraftLiveStateProvider
import com.map2drone.flight.nav.AppNavigator
import com.map2drone.flight.nav.AppViewModel
import com.map2drone.flight.nav.DetailDestination
import com.map2drone.flight.nav.TopLevelDestination
import com.map2drone.flight.platform.ConnectionTestViewModel
import com.map2drone.flight.platform.FlightPlatform
import com.map2drone.flight.preflight.PreflightViewModel
import com.map2drone.flight.review.FlightReviewViewModel
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.ui.fly.FlyScreen
import com.map2drone.flight.ui.fly.FlyViewModel
import com.map2drone.flight.ui.history.HistoryScreen
import com.map2drone.flight.ui.home.HomeScreen
import com.map2drone.flight.ui.home.HomeViewModel
import com.map2drone.flight.ui.missions.MissionsScreen
import com.map2drone.flight.ui.settings.DeveloperDiagnosticsScreen
import com.map2drone.flight.ui.settings.SettingsScreen

// ── Top-level tabs ──────────────────────────────────────────────────────────

@Composable
fun HomeTab(nav: AppNavigator, library: MissionLibraryRepository, liveStateProvider: AircraftLiveStateProvider, appViewModel: AppViewModel) {
    val vm: HomeViewModel = viewModel(
        factory = viewModelFactory { initializer {
            HomeViewModel(
                library = library,
                selectedMissionId = appViewModel.selectedMissionId,
                liveStateProvider = liveStateProvider,
                onInvalidSelection = { appViewModel.selectMission(null) },
            )
        } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    HomeScreen(
        state = state,
        onFly = { state.mission?.let { nav.push(DetailDestination.Preflight(it.id)) } },
        onMissions = { nav.selectTab(TopLevelDestination.MISSIONS) },
    )
}

@Composable
fun MissionsTab(nav: AppNavigator, library: MissionLibraryRepository) {
    val vm: MissionLibraryViewModel = viewModel(
        factory = viewModelFactory { initializer { MissionLibraryViewModel(library) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }

    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val raw = runCatching {
                resolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (raw != null) {
                vm.import(raw, uri.lastPathSegment ?: uri.toString()) { entry ->
                    nav.push(DetailDestination.MissionDetail(entry.id))
                }
            }
        }
    }

    MissionsScreen(
        state = state,
        onPickMission = { picker.launch(arrayOf("*/*")) },
        onOpen = { id -> nav.push(DetailDestination.MissionDetail(id)) },
    )
}

@Composable
fun FlyTab(nav: AppNavigator, library: MissionLibraryRepository, liveStateProvider: AircraftLiveStateProvider, appViewModel: AppViewModel) {
    val vm: FlyViewModel = viewModel(
        factory = viewModelFactory { initializer {
            FlyViewModel(
                library = library,
                selectedMissionId = appViewModel.selectedMissionId,
                liveStateProvider = liveStateProvider,
                onInvalidSelection = { appViewModel.selectMission(null) },
            )
        } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    FlyScreen(
        state = state,
        onMissions = { nav.selectTab(TopLevelDestination.MISSIONS) },
    )
}

@Composable
fun HistoryTab(nav: AppNavigator, history: FlightHistoryRepository) {
    val vm: FlightHistoryViewModel = viewModel(
        factory = viewModelFactory { initializer { FlightHistoryViewModel(history) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }

    HistoryScreen(
        entries = state,
        onOpen = { sessionId -> nav.push(DetailDestination.Review(sessionId)) },
    )
}

@Composable
fun SettingsTab(nav: AppNavigator) {
    SettingsScreen(
        onOpenDiagnostics = { nav.push(DetailDestination.DeveloperDiagnostics) },
    )
}

// ── Detail destinations ─────────────────────────────────────────────────────

@Composable
fun MissionDetailRoute(missionId: String, nav: AppNavigator, library: MissionLibraryRepository, appViewModel: AppViewModel) {
    val vm: MissionDetailViewModel = viewModel(
        factory = viewModelFactory { initializer { MissionDetailViewModel(library) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val selectedMissionId by appViewModel.selectedMissionId.collectAsStateWithLifecycle()
    LaunchedEffect(missionId) { vm.load(missionId) }

    MissionDetailScreen(
        detail = state,
        onBack = { nav.back() },
        onPreflight = { nav.push(DetailDestination.Preflight(missionId)) },
        onRemove = {
            library.remove(missionId)
            if (selectedMissionId == missionId) appViewModel.selectMission(null)
            nav.clearDetail()
        },
        selected = selectedMissionId == missionId,
        onSelect = { appViewModel.selectMission(missionId) },
    )
}

@Composable
fun PreflightRoute(
    missionId: String,
    nav: AppNavigator,
    library: MissionLibraryRepository,
    allowsMissionExecution: Boolean,
    appViewModel: AppViewModel,
) {
    val vm: PreflightViewModel = viewModel(
        factory = viewModelFactory { initializer {
            PreflightViewModel(library, allowsMissionExecution = allowsMissionExecution)
        } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(missionId) { vm.run(missionId) }

    PreflightScreen(
        state = state,
        onBack = { nav.back() },
        onRun = { vm.run(missionId) },
        onStart = {
            state.result?.let { result ->
                if (result.canStart) {
                    appViewModel.selectMission(missionId)
                    nav.clearDetail()
                    nav.selectTab(TopLevelDestination.FLY)
                }
            }
        },
    )
}

@Composable
fun ReviewRoute(
    sessionId: String,
    nav: AppNavigator,
    history: FlightHistoryRepository,
    logFileReader: (String) -> ByteArray?,
) {
    val vm: FlightReviewViewModel = viewModel(
        factory = viewModelFactory { initializer { FlightReviewViewModel(history, logFileReader) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(sessionId) { vm.load(sessionId) }

    FlightReviewScreen(
        summary = state,
        onBack = { nav.back() },
    )
}

@Composable
fun DeveloperDiagnosticsRoute(
    nav: AppNavigator,
    platform: FlightPlatform,
    logSink: LogSink,
) {
    DeveloperDiagnosticsScreen(
        onBack = { nav.back() },
        onOpen = { nav.push(DetailDestination.Diagnostics) },
    )
}

@Composable
fun DiagnosticsRoute(
    nav: AppNavigator,
    platform: FlightPlatform,
    logSink: LogSink,
) {
    val vm: ConnectionTestViewModel = viewModel(
        factory = viewModelFactory { initializer { ConnectionTestViewModel(platform, logSink) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val logPath by vm.logPath.collectAsStateWithLifecycle()

    DjiConnectionTestScreen(
        state = state,
        busy = busy,
        logPath = logPath,
        onConnect = vm::connect,
        onDisconnect = vm::disconnect,
        onRefreshHome = vm::refreshHomePoint,
        onProbeCapabilities = vm::probeCapabilities,
        onCheckVirtualStick = vm::checkVirtualStick,
        onEnableVirtualStick = vm::enableVirtualStick,
        onDisableVirtualStick = vm::disableVirtualStick,
        onStartCommandTest = vm::startVirtualStickCommandTest,
        onStartScript = vm::startVirtualStickScript,
        onStopCommandTest = vm::stopVirtualStickCommandTest,
        onSimulateHeartbeatLoss = vm::simulateHeartbeatLoss,
        onEmergencyVirtualStick = vm::emergencyVirtualStick,
        onBack = { nav.back() },
    )
}
