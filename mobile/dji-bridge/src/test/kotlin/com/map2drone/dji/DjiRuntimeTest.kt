package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubCameraState
import com.map2drone.dji.bridge.DjiStubConnectionState
import com.map2drone.dji.bridge.DjiStubGimbalState
import com.map2drone.dji.bridge.DjiStubProductInfo
import com.map2drone.dji.bridge.DjiStubProductType
import com.map2drone.dji.bridge.DjiStubRtkStatus
import com.map2drone.dji.bridge.DjiStubSdkState
import com.map2drone.m2d.aircraft.AircraftState
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.gimbal.GimbalState
import com.map2drone.m2d.rtk.RtkStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DjiRuntimeTest {

    @Test
    fun `runtime normalizes lifecycle phases`() = runTest {
        val bridge = TestFakeBridge(initialLifecycle = DjiStubSdkState.REGISTERING)
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        assertEquals(DjiSdkPhase.REGISTERING, runtime.lifecycle.value.phase)

        bridge.lifecycleFlow.value = DjiStubSdkState.READY
        runCurrent()
        assertEquals(DjiSdkPhase.READY, runtime.lifecycle.value.phase)
        runtime.dispose()
    }

    @Test
    fun `runtime normalizes connection product and product info`() = runTest {
        val bridge = TestFakeBridge(
            generation = DjiSdkGeneration.V4,
            initialConnection = DjiStubConnectionState.CONNECTED,
            initialProduct = DjiStubProductType.MAVIC_AIR_2S,
            initialProductInfo = DjiStubProductInfo("DJI Air 2S", firmwareVersion = "02.04.19.02"),
        )
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        assertEquals(AircraftState.CONNECTED, runtime.connection.value)
        assertEquals(DjiProduct.AIR_2S, runtime.product.value)
        val info = runtime.productInfo.value
        assertNotNull(info)
        assertEquals("DJI Air 2S", info!!.model)
        assertEquals("02.04.19.02", info.firmwareVersion)
        assertEquals(DjiSdkGeneration.V4, info.generation)
        runtime.dispose()
    }

    @Test
    fun `runtime normalizes telemetry camera gimbal and rtk`() = runTest {
        val bridge = TestFakeBridge()
        bridge.telemetryFlow.value = bridge.telemetrySample()
        bridge.cameraFlow.value = DjiStubCameraState.SHOOTING_INTERVAL
        bridge.gimbalFlow.value = DjiStubGimbalState(pitchDeg = -45.0, yawDeg = 90.0, rollDeg = 0.0)
        bridge.rtkFlow.value = bridge.rtkSample(DjiStubRtkStatus.FLOAT)
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        assertNotNull(runtime.telemetry.value)
        assertEquals(CameraState.CAPTURING_INTERVAL, runtime.cameraState.value)
        assertEquals(GimbalState.IDLE, runtime.gimbalState.value?.state)
        assertEquals(-45.0, runtime.gimbalState.value?.pitchDeg)
        assertEquals(90.0, runtime.gimbalState.value?.yawDeg)
        assertEquals(RtkStatus.FLOAT, runtime.rtkState.value?.status)
        assertEquals(1.2, runtime.rtkState.value?.accuracyCm)
        runtime.dispose()
    }

    @Test
    fun `runtime maps last error to aircraft error`() = runTest {
        val bridge = TestFakeBridge(initialError = com.map2drone.dji.bridge.DjiStubError.REGISTRATION_REQUIRED)
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        assertEquals(AircraftError.REGISTRATION_REQUIRED, runtime.lastError.value)
        runtime.dispose()
    }

    @Test
    fun `dispose cancels collectors and disposes the bridge`() = runTest {
        val bridge = TestFakeBridge()
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        runtime.dispose()

        assertTrue(bridge.disposed)
        // Collectors are cancelled: no further updates flow through.
        bridge.lifecycleFlow.value = DjiStubSdkState.READY
        runCurrent()
        assertEquals(DjiSdkPhase.NOT_INITIALIZED, runtime.lifecycle.value.phase)
    }

    @Test
    fun `initialize with null context fails without touching the bridge`() = runTest {
        val bridge = TestFakeBridge()
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)

        val result = runtime.initialize(null)

        assertTrue(result.isFailure)
        assertEquals(AircraftError.REGISTRATION_REQUIRED, result.exceptionOrNull())
        assertEquals(false, bridge.initialized)
        runtime.dispose()
    }

    @Test
    fun `absent data stays null or idle`() = runTest {
        val bridge = TestFakeBridge()
        val runtime = DjiSdkRuntime(bridge, scope = backgroundScope)
        runCurrent()

        assertNull(runtime.product.value)
        assertNull(runtime.telemetry.value)
        assertNull(runtime.productInfo.value)
        assertNull(runtime.gimbalState.value)
        assertNull(runtime.rtkState.value)
        assertNull(runtime.lastError.value)
        assertEquals(CameraState.IDLE, runtime.cameraState.value)
        runtime.dispose()
    }
}