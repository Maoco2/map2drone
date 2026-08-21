package com.map2drone.flight.map

/**
 * Fase 14E — local map camera (zoom/pan) for the Fly map. Pure data + transform;
 * no GIS, no DJI. `scale = 1` fits the whole mission; offsets are normalized
 * ([0..1]) pan deltas.
 */
data class MapCamera(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    fun zoomIn(): MapCamera = copy(scale = (scale * 1.25f).coerceIn(1f, 8f))

    fun zoomOut(): MapCamera = copy(scale = (scale / 1.25f).coerceAtLeast(1f))

    fun fit(): MapCamera = MapCamera()

    /** Centers the normalized point (nx, ny) at the current zoom level. */
    fun centerOn(nx: Float, ny: Float): MapCamera = copy(
        offsetX = -(nx - 0.5f) * scale,
        offsetY = -(ny - 0.5f) * scale,
    )

    /** Applies zoom/pan to a normalized [0..1] point. */
    fun transform(nx: Float, ny: Float): Pair<Float, Float> =
        ((nx - 0.5f) * scale + 0.5f + offsetX) to ((ny - 0.5f) * scale + 0.5f + offsetY)
}
