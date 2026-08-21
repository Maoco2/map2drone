package com.map2drone.flight.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.map2drone.flight.history.FlightHistoryRepository
import com.map2drone.flight.library.MissionLibraryRepository
import com.map2drone.flight.library.SelectedMissionStore
import com.map2drone.flight.live.AircraftLiveStateProvider
import com.map2drone.flight.nav.AppNavigator
import com.map2drone.flight.nav.AppViewModel
import com.map2drone.flight.nav.DetailDestination
import com.map2drone.flight.nav.TopLevelDestination
import com.map2drone.flight.platform.FlightPlatform
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.ui.components.Map2DroneBottomBar
import com.map2drone.flight.ui.splash.SplashScreen

/**
 * Fase 14B.1 — application host. Shows the Map2Drone splash first, then owns the
 * bottom-navigation shell and dispatches to the top-level tabs and pushed detail
 * destinations. MainActivity stays a thin Android host.
 */
@Composable
fun Map2DroneApp(
    library: MissionLibraryRepository,
    history: FlightHistoryRepository,
    selectedMissionStore: SelectedMissionStore,
    liveStateProvider: AircraftLiveStateProvider,
    logSink: LogSink,
    logFileReader: (String) -> ByteArray?,
    platform: () -> FlightPlatform,
) {
    var started by rememberSaveable { mutableStateOf(false) }
    if (!started) {
        SplashScreen(onStart = { started = true })
        return
    }

    val appViewModel: AppViewModel = viewModel(
        factory = viewModelFactory { initializer { AppViewModel(selectedMissionStore) } },
    )
    val navigator = appViewModel.navigator
    val tab by navigator.selectedTab.collectAsStateWithLifecycle()
    val detail by navigator.detail.collectAsStateWithLifecycle()

    BackHandler(enabled = detail != null) { navigator.back() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (detail == null) {
                Map2DroneBottomBar(selected = tab, onSelect = navigator::selectTab)
            }
        },
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding).fillMaxSize()) {
            when (val d = detail) {
                is DetailDestination.MissionDetail -> MissionDetailRoute(d.missionId, navigator, library, appViewModel)
                is DetailDestination.Preflight -> PreflightRoute(d.missionId, navigator, library, platform().allowsMissionExecution, appViewModel)
                is DetailDestination.Review -> ReviewRoute(d.sessionId, navigator, history, logFileReader)
                DetailDestination.DeveloperDiagnostics -> DeveloperDiagnosticsRoute(navigator, platform(), logSink)
                DetailDestination.Diagnostics -> DiagnosticsRoute(navigator, platform(), logSink)
                null -> when (tab) {
                    TopLevelDestination.HOME -> HomeTab(navigator, library, liveStateProvider, appViewModel)
                    TopLevelDestination.MISSIONS -> MissionsTab(navigator, library)
                    TopLevelDestination.FLY -> FlyTab(navigator, library, liveStateProvider, appViewModel)
                    TopLevelDestination.HISTORY -> HistoryTab(navigator, history)
                    TopLevelDestination.SETTINGS -> SettingsTab(navigator)
                }
            }
        }
    }
}
