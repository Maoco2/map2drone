package com.map2drone.flight

import android.content.Context
import com.map2drone.flight.platform.ConnectionTestUiState
import com.map2drone.flight.platform.ConnectionTestViewModel
import com.map2drone.flight.platform.FlightPlatform
import com.map2drone.flight.platform.SdkLoadError
import com.map2drone.flight.platform.SdkLoadState
import com.map2drone.flight.platform.sanitizeSdkLoadError
import com.map2drone.flight.session.LogSink
import com.map2drone.flight.session.PlatformAdapters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.TestScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 13B crash fix — the typed DJI SDK load state surfaced on the
 * CONNECTION TEST screen must never crash the ViewModel or leak internals.
 */
class SdkLoadStateTest {

    private class FakePlatform(initial: ConnectionTestUiState) : FlightPlatform {
        override val adapters: PlatformAdapters? = null
        override val allowsMissionExecution: Boolean = false
        private val _connectionTest = MutableStateFlow(initial)
        override val connectionTest: StateFlow<ConnectionTestUiState> = _connectionTest.asStateFlow()
        override fun initialize(context: Context) = Unit
        override fun connect(): Result<Unit> = Result.success(Unit)
        override fun disconnect() = Unit
        override fun dispose() = Unit
    }

    @Test
    fun defaultUiStateIsNotStarted() {
        val state = ConnectionTestUiState()
        assertEquals(SdkLoadState.NOT_STARTED, state.sdkLoadState)
        assertNull(state.sdkLoadError)
    }

    @Test
    fun sanitizeSdkLoadErrorOmitsStackFramesAndSecrets() {
        val error = NoClassDefFoundError(
            "Failed resolution of: Ldji/sdk/sdkmanager/DJISDKManager\$SDKManagerCallback;",
        )
        error.stackTrace = arrayOf(
            StackTraceElement("com.map2drone.dji.v4.DjiV4SdkBridge", "<init>", "DjiV4SdkBridge.kt", 78),
            StackTraceElement("com.map2drone.flight.MainActivity", "getPlatformRef", "MainActivity.kt", 47),
        )

        val sanitized = sanitizeSdkLoadError(error)

        assertEquals("DJI_SDK_LOAD_FAILED", sanitized.code)
        assertFalse(sanitized.message.contains("com.map2drone"), "must not leak internal stack frames")
        assertFalse(sanitized.message.contains("DjiV4SdkBridge"))
        assertFalse(sanitized.message.contains("Caused by"), "must not leak the exception chain")
        assertFalse(sanitized.message.contains("DJI_API_KEY"), "must not leak secrets")
        assertTrue(sanitized.message.contains("NoClassDefFoundError"), "keeps only the exception type")
    }

    @Test
    fun failedStateIsExposedThroughViewModelWithoutCrashing() {
        val failed = ConnectionTestUiState(
            isSimulator = false,
            phaseLabel = "ERROR",
            sdkLoadState = SdkLoadState.FAILED,
            sdkLoadError = SdkLoadError("DJI_SDK_LOAD_FAILED", "The DJI SDK could not be loaded."),
        )
        val logSink = LogSink { _, _ -> "/fake/log.m2dlog" }
        val vm = ConnectionTestViewModel(FakePlatform(failed), logSink, TestScope())

        assertEquals(SdkLoadState.FAILED, vm.state.value.sdkLoadState)
        assertEquals("DJI_SDK_LOAD_FAILED", vm.state.value.sdkLoadError?.code)
    }
}