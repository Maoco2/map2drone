package com.map2drone.dji

import com.map2drone.m2d.aircraft.AircraftCapabilities
import com.map2drone.m2d.aircraft.AircraftEvent
import com.map2drone.m2d.aircraft.AircraftType
import com.map2drone.m2d.aircraft.GpsStatus
import com.map2drone.m2d.flight.AircraftCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DjiAdapterTest {

    private fun TestScope.readyBridge(
        bridge: TestFakeBridge = TestFakeBridge(),
        lifecycle: com.map2drone.dji.bridge.DjiStubSdkState = com.map2drone.dji.bridge.DjiStubSdkState.READY,
        connection: com.map2drone.dji.bridge.DjiStubConnectionState = com.map2drone.dji.bridge.DjiStubConnectionState.CONNECTED,
        product: com.map2drone.dji.bridge.DjiStubProductType = com.map2drone.dji.bridge.DjiStubProductType.UNKNOWN,
    ): Pair<TestFakeBridge, DjiSdkRuntime> {
        bridge.lifecycleFlow.value = lifecycle
        bridge.connectionFlow.value = connection
        bridge.productFlow.value = product
        return bridge to DjiSdkRuntime(bridge, scope = backgroundScope)
    }

    // ── SDK not ready ───────────────────────────────────────────────────────
    @Test
    fun `connect fails when the sdk is not ready`() = runTest {
        val bridge = TestFakeBridge()
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        val result = adapter.connect()

        assertTrue(result.isFailure)
        assertEquals(AircraftError.SDK_UNAVAILABLE, result.exceptionOrNull())
        assertEquals(AircraftCapabilities.NONE, adapter.capabilities)
        assertNull(runtime.telemetry.value)
        adapter.dispose()
    }

    @Test
    fun `connect fails when the sdk lifecycle is in error`() = runTest {
        val bridge = TestFakeBridge(initialLifecycle = com.map2drone.dji.bridge.DjiStubSdkState.ERROR)
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        assertTrue(adapter.connect().isFailure)
        adapter.dispose()
    }

    // ── SDK available, no aircraft connected ────────────────────────────────
    @Test
    fun `no product connected exposes NONE capabilities`() = runTest {
        val bridge = TestFakeBridge(
            initialLifecycle = com.map2drone.dji.bridge.DjiStubSdkState.READY,
            initialConnection = com.map2drone.dji.bridge.DjiStubConnectionState.DISCONNECTED,
        )
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        assertEquals(AircraftCapabilities.NONE, adapter.capabilities)
        adapter.dispose()
    }

    // ── SDK ready, product connected ────────────────────────────────────────
    @Test
    fun `connected product exposes normalized capabilities`() = runTest {
        val bridge = TestFakeBridge(initialProduct = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        val (_, runtime) = readyBridge(bridge, product = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        val caps = adapter.capabilities
        assertTrue(caps.supportsMissionExecution)
        assertTrue(caps.supportsVirtualStick)
        assertEquals(AircraftType.DJI, adapter.type)
        adapter.dispose()
    }

    @Test
    fun `connected Air 2S exposes conservative V4 capabilities`() = runTest {
        val bridge = TestFakeBridge(initialProduct = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_AIR_2S)
        val (_, runtime) = readyBridge(bridge, product = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_AIR_2S)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        val caps = adapter.capabilities
        assertFalse(caps.supportsMissionExecution)
        assertFalse(caps.supportsVirtualStick)
        adapter.dispose()
    }

    @Test
    fun `telemetry is normalized from the bridge sample`() = runTest {
        val bridge = TestFakeBridge()
        bridge.telemetryFlow.value = bridge.telemetrySample(gps = com.map2drone.dji.bridge.DjiStubGpsStatus.RTK_FIXED)
        val (_, runtime) = readyBridge(bridge)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        val snap = runtime.telemetry.value
        assertTrue(snap != null)
        assertEquals(41.39, snap!!.latitude)
        assertEquals(2.16, snap.longitude)
        assertEquals(100.0, snap.altitudeMslMeters)
        assertEquals(45.0, snap.headingDeg)
        assertEquals(5.0, snap.groundSpeedMps)
        assertEquals(88.0, snap.batteryPercent)
        assertEquals(GpsStatus.RTK_FIXED, snap.gpsStatus)
        assertEquals(true, snap.isArmed)
        adapter.dispose()
    }

    @Test
    fun `connect emits connection changed event on success`() = runTest {
        val bridge = TestFakeBridge(initialProduct = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        val (_, runtime) = readyBridge(bridge, product = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)
        val received = mutableListOf<AircraftEvent>()
        val job = launch { adapter.events.collect { received += it } }
        runCurrent()

        assertTrue(adapter.connect().isSuccess)
        runCurrent()

        assertTrue(received.any { it == AircraftEvent.ConnectionChanged(true) })
        job.cancel()
        adapter.dispose()
    }

    @Test
    fun `bridge connect failure propagates as a typed error`() = runTest {
        val bridge = TestFakeBridge(connectResult = Result.failure(AircraftError.PRODUCT_DISCONNECTED))
        val (_, runtime) = readyBridge(bridge)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        val result = adapter.connect()

        assertTrue(result.isFailure)
        assertEquals(AircraftError.PRODUCT_DISCONNECTED, result.exceptionOrNull())
        adapter.dispose()
    }

    @Test
    fun `disconnect emits disconnected events`() = runTest {
        val bridge = TestFakeBridge(initialProduct = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        val (_, runtime) = readyBridge(bridge, product = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)
        val received = mutableListOf<AircraftEvent>()
        val job = launch { adapter.events.collect { received += it } }
        runCurrent()

        adapter.disconnect()
        runCurrent()

        assertTrue(received.any { it == AircraftEvent.ConnectionChanged(false) })
        job.cancel()
        adapter.dispose()
    }

    // ── Flight control is out of scope for the wiring phase ─────────────────
    @Test
    fun `commands are not supported and fail with not implemented`() = runTest {
        val bridge = TestFakeBridge(initialProduct = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        val (_, runtime) = readyBridge(bridge, product = com.map2drone.dji.bridge.DjiStubProductType.MAVIC_3E)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)

        assertFalse(adapter.supports(AircraftCommand.TakeOff(10.0)))

        val result = adapter.command(AircraftCommand.TakeOff(10.0))
        assertTrue(result.isFailure)
        assertEquals(AircraftError.NOT_IMPLEMENTED, result.exceptionOrNull())
        adapter.dispose()
    }

    @Test
    fun `error flow is reported as aircraft error events`() = runTest {
        val bridge = TestFakeBridge(initialError = com.map2drone.dji.bridge.DjiStubError.REGISTRATION_REQUIRED)
        val (_, runtime) = readyBridge(bridge)
        runCurrent()
        val adapter = DjiAdapter(runtime, scope = backgroundScope)
        val received = mutableListOf<AircraftEvent>()
        val job = launch { adapter.events.collect { received += it } }
        runCurrent()

        assertEquals(AircraftError.REGISTRATION_REQUIRED, runtime.lastError.value)
        assertTrue(received.any { it is AircraftEvent.Error && it.code == "REGISTRATION_REQUIRED" })
        job.cancel()
        adapter.dispose()
    }
}