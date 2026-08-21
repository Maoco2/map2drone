package com.map2drone.dji

import com.map2drone.dji.bridge.DjiStubCameraState
import com.map2drone.dji.bridge.DjiStubGimbalState
import com.map2drone.dji.bridge.DjiStubProductInfo
import com.map2drone.dji.bridge.DjiStubRtkState
import com.map2drone.dji.bridge.DjiStubRtkStatus
import com.map2drone.dji.bridge.DjiStubSdkState
import com.map2drone.m2d.camera.CameraState
import com.map2drone.m2d.gimbal.GimbalState
import com.map2drone.m2d.rtk.RtkStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DjiCameraGimbalMappingTest {

    @Test
    fun `camera states map to internal capture states`() {
        assertEquals(CameraState.IDLE, DjiMapping.mapCameraState(DjiStubCameraState.IDLE))
        assertEquals(CameraState.TRIGGERING, DjiMapping.mapCameraState(DjiStubCameraState.SHOOTING_SINGLE))
        assertEquals(CameraState.CAPTURING_INTERVAL, DjiMapping.mapCameraState(DjiStubCameraState.SHOOTING_INTERVAL))
        assertEquals(CameraState.CAPTURING_DISTANCE, DjiMapping.mapCameraState(DjiStubCameraState.SHOOTING_DISTANCE))
        assertEquals(CameraState.IDLE, DjiMapping.mapCameraState(DjiStubCameraState.SHOOTING_VIDEO))
        assertEquals(CameraState.IDLE, DjiMapping.mapCameraState(DjiStubCameraState.UNKNOWN))
    }

    @Test
    fun `gimbal attitude maps to an idle snapshot`() {
        val snap = DjiMapping.mapGimbal(DjiStubGimbalState(pitchDeg = -30.0, yawDeg = 15.0, rollDeg = 0.0))
        assertEquals(GimbalState.IDLE, snap.state)
        assertEquals(-30.0, snap.pitchDeg)
        assertEquals(15.0, snap.yawDeg)
    }

    @Test
    fun `rtk statuses map to internal rtk statuses`() {
        assertEquals(RtkStatus.NONE, DjiMapping.mapRtkStatus(DjiStubRtkStatus.NONE))
        assertEquals(RtkStatus.SINGLE, DjiMapping.mapRtkStatus(DjiStubRtkStatus.SINGLE))
        assertEquals(RtkStatus.FLOAT, DjiMapping.mapRtkStatus(DjiStubRtkStatus.FLOAT))
        assertEquals(RtkStatus.RTK_FIXED, DjiMapping.mapRtkStatus(DjiStubRtkStatus.RTK_FIXED))
    }

    @Test
    fun `rtk state maps to an rtk snapshot with accuracy`() {
        val snap = DjiMapping.mapRtk(DjiStubRtkState(DjiStubRtkStatus.RTK_FIXED, satellites = 20, accuracyCm = 1.0))
        assertEquals(RtkStatus.RTK_FIXED, snap.status)
        assertEquals(1.0, snap.accuracyCm)
    }

    @Test
    fun `sdk states map to normalized phases`() {
        assertEquals(DjiSdkPhase.NOT_INITIALIZED, DjiMapping.mapSdkState(DjiStubSdkState.NOT_INITIALIZED))
        assertEquals(DjiSdkPhase.INITIALIZING, DjiMapping.mapSdkState(DjiStubSdkState.INITIALIZING))
        assertEquals(DjiSdkPhase.REGISTERING, DjiMapping.mapSdkState(DjiStubSdkState.REGISTERING))
        assertEquals(DjiSdkPhase.READY, DjiMapping.mapSdkState(DjiStubSdkState.READY))
        assertEquals(DjiSdkPhase.ERROR, DjiMapping.mapSdkState(DjiStubSdkState.ERROR))
    }

    @Test
    fun `product info maps with the declared generation`() {
        val info = DjiMapping.mapProductInfo(
            DjiStubProductInfo("DJI Air 2S", "02.04.19.02"),
            generation = DjiSdkGeneration.V4,
        )
        assertEquals("DJI Air 2S", info?.model)
        assertEquals("02.04.19.02", info?.firmwareVersion)
        assertEquals(DjiSdkGeneration.V4, info?.generation)
    }

    @Test
    fun `null product info maps to null`() {
        assertNull(DjiMapping.mapProductInfo(null, DjiSdkGeneration.V5))
    }
}