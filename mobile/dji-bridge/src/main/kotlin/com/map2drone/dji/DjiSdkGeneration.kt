package com.map2drone.dji

/**
 * Which DJI Mobile SDK generation a [DjiProduct] (or an adapter) targets.
 *
 * MSDK V4 and MSDK V5 are architecturally incompatible and cannot coexist in a
 * single APK (they register conflicting components/services and require separate
 * app registration). A product belongs to exactly one generation.
 */
enum class DjiSdkGeneration {
    /** MSDK V4 (`dji.sdk.*`) — required by the DJI Air 2S and legacy consumer models. */
    V4,

    /** MSDK V5 (`dji.v5.*`) — required by modern enterprise/prosumer models. */
    V5,
}