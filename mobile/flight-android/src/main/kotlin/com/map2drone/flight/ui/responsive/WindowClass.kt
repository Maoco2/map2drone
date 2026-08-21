package com.map2drone.flight.ui.responsive

/** Fase 14E — responsive window classes. */
enum class WindowClass { COMPACT, MEDIUM, EXPANDED }

/**
 * Material 3-style breakpoints: <600dp compact (phone), 600–840dp medium
 * (landscape / small tablet), ≥840dp expanded (tablet / controller).
 */
fun windowClass(widthDp: Float): WindowClass = when {
    widthDp < 600f -> WindowClass.COMPACT
    widthDp < 840f -> WindowClass.MEDIUM
    else -> WindowClass.EXPANDED
}
