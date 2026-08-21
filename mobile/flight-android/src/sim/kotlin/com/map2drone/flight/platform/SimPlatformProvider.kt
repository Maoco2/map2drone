package com.map2drone.flight.platform

import android.content.Context
import com.map2drone.flight.session.PlatformAdapters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Simulator flavor: no DJI SDK linked, mission execution allowed. */
private class SimPlatform : FlightPlatform {

    override val adapters: PlatformAdapters? = null
    override val allowsMissionExecution: Boolean = true

    private val _connectionTest = MutableStateFlow(
        ConnectionTestUiState(
            isSimulator = true,
            phaseLabel = "SIMULATOR",
            connectionLabel = "SIMULATOR",
        ),
    )
    override val connectionTest: StateFlow<ConnectionTestUiState> = _connectionTest.asStateFlow()

    override fun initialize(context: Context) = Unit
    override fun connect(): Result<Unit> = Result.success(Unit)
    override fun disconnect() = Unit
    override fun dispose() = Unit
}

/** Per-flavor provider hook consumed by MainActivity. */
object PlatformProviderImpl : PlatformProvider {
    override fun create(context: Context): FlightPlatform = SimPlatform()
}