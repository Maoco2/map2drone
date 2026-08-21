package com.map2drone.flight.nav

import androidx.lifecycle.ViewModel
import com.map2drone.flight.library.SelectedMissionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fase 14B — top-level destinations of the operator flow, shown in the bottom
 * navigation bar. `FLY` is emphasized visually but is not wired to any real
 * flight execution yet.
 */
enum class TopLevelDestination(val label: String) {
    HOME("Inicio"),
    MISSIONS("Misiones"),
    FLY("Volar"),
    HISTORY("Historial"),
    SETTINGS("Ajustes"),
}

/**
 * Detail screens pushed full-screen over the current tab (they hide the bottom
 * bar). Each tab keeps its own back stack so switching destinations preserves
 * where the operator left off.
 */
sealed interface DetailDestination {
    data class MissionDetail(val missionId: String) : DetailDestination
    data class Preflight(val missionId: String) : DetailDestination
    data class Review(val sessionId: String) : DetailDestination
    data object DeveloperDiagnostics : DetailDestination
    data object Diagnostics : DetailDestination
}

/**
 * Fase 14B — minimal back-stack navigator with per-tab detail stacks and no
 * navigation library. Survives configuration changes via [AppViewModel].
 */
class AppNavigator {
    private val _selectedTab = MutableStateFlow(TopLevelDestination.HOME)
    val selectedTab: StateFlow<TopLevelDestination> = _selectedTab.asStateFlow()

    private val stacks = mutableMapOf<TopLevelDestination, ArrayDeque<DetailDestination>>()

    private val _detail = MutableStateFlow<DetailDestination?>(null)
    val detail: StateFlow<DetailDestination?> = _detail.asStateFlow()

    /** Switches to [tab], restoring its detail stack (or clearing it if re-selected). */
    fun selectTab(tab: TopLevelDestination) {
        if (tab == _selectedTab.value) {
            clearDetail()
            return
        }
        _selectedTab.value = tab
        _detail.value = stacks[tab]?.lastOrNull()
    }

    /** Pushes a detail screen onto the current tab's stack. */
    fun push(destination: DetailDestination) {
        val stack = stacks.getOrPut(_selectedTab.value) { ArrayDeque() }
        stack.addLast(destination)
        _detail.value = destination
    }

    /** Pops the top detail screen; returns true when something was popped. */
    fun back(): Boolean {
        val stack = stacks[_selectedTab.value] ?: return false
        if (stack.isEmpty()) return false
        stack.removeLast()
        _detail.value = stack.lastOrNull()
        return true
    }

    /** Clears the current tab's detail stack (back to the tab root). */
    fun clearDetail() {
        stacks[_selectedTab.value]?.clear()
        _detail.value = null
    }

    fun canGoBack(): Boolean = stacks[_selectedTab.value]?.isNotEmpty() == true
}

class AppViewModel(private val store: SelectedMissionStore) : ViewModel() {
    val navigator = AppNavigator()

    /** Fase 14C — id of the mission currently selected for flight (persisted). */
    private val _selectedMissionId = MutableStateFlow(store.get())
    val selectedMissionId: StateFlow<String?> = _selectedMissionId.asStateFlow()

    /** Selects (or clears, when [id] is null) the active mission. */
    fun selectMission(id: String?) {
        if (id == null) store.clear() else store.set(id)
        _selectedMissionId.value = id
    }
}
