package com.map2drone.dji

/**
 * Typed error carrier for the DJI boundary.
 *
 * The domain (m2d-core) intentionally has no DJI types; adapters surface failures
 * through the existing `Result<T>` / `AircraftEvent.Error` channels. [AircraftError]
 * lives at the boundary so adapters can report structured failures without leaking
 * any SDK type into the engines.
 */
sealed class AircraftError(message: String) : Exception(message) {
    abstract val code: String

    /** The SDK is not initialized, not registered, or not present in the build. */
    data object SDK_UNAVAILABLE : AircraftError("DJI SDK is not initialized or available") {
        override val code: String = "SDK_UNAVAILABLE"
    }

    /** The app has not completed DJI application registration (API key). */
    data object REGISTRATION_REQUIRED : AircraftError("DJI app registration required") {
        override val code: String = "REGISTRATION_REQUIRED"
    }

    /** The SDK is available but no DJI product is connected. */
    data object PRODUCT_DISCONNECTED : AircraftError("No DJI product connected") {
        override val code: String = "PRODUCT_DISCONNECTED"
    }

    /** The connected product does not support the requested operation. */
    data object UNSUPPORTED : AircraftError("Operation not supported by this product") {
        override val code: String = "UNSUPPORTED"
    }

    /** A DJI command timed out. */
    data object TIMEOUT : AircraftError("DJI command timed out") {
        override val code: String = "TIMEOUT"
    }

    /** Operation intentionally not implemented yet (Fase 13A spike scope). */
    data object NOT_IMPLEMENTED : AircraftError("Not implemented in the Fase 13A spike") {
        override val code: String = "NOT_IMPLEMENTED"
    }

    /** Catch-all for SDK errors that have no typed equivalent. */
    data class Generic(override val code: String, override val message: String) : AircraftError(message)
}