package com.map2drone.flight.nav

import androidx.lifecycle.ViewModel
import com.map2drone.flight.preflight.PreflightResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Screens of the simple app navigation (no navigation library). */
sealed interface AppScreen {
    data object Library : AppScreen
    data class MissionDetail(val missionId: String) : AppScreen
    data class Preflight(val missionId: String) : AppScreen
    data class Flight(val missionId: String, val preflight: PreflightResult) : AppScreen
    data object History : AppScreen
    data class Review(val sessionId: String) : AppScreen
}

/** Minimal back-stack navigator (survives configuration changes via [AppViewModel]). */
class AppNavigator {
    private val _current = MutableStateFlow<AppScreen>(AppScreen.Library)
    val current: StateFlow<AppScreen> = _current.asStateFlow()
    private val backStack = ArrayDeque<AppScreen>()

    fun go(screen: AppScreen) {
        backStack.addLast(_current.value)
        _current.value = screen
    }

    fun back() {
        if (backStack.isNotEmpty()) {
            _current.value = backStack.removeLast()
        }
    }

    fun canGoBack(): Boolean = backStack.isNotEmpty()

    fun reset() {
        backStack.clear()
        _current.value = AppScreen.Library
    }
}

class AppViewModel : ViewModel() {
    val navigator = AppNavigator()
}