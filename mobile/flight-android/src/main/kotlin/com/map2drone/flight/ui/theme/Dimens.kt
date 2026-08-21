package com.map2drone.flight.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Fase 14B — spacing and shape tokens. Spacing follows a 4.dp grid; avoid
 * hard-coded dp values in screen composables.
 */
object Dimens {
    val spacingXs = 4.dp
    val spacingSm = 8.dp
    val spacingMd = 12.dp
    val spacingLg = 16.dp
    val spacingXl = 24.dp
    val spacingXxl = 32.dp

    val cornerSm = 8.dp
    val cornerMd = 12.dp
    val cornerLg = 16.dp
}

/** Material shapes driven by the [Dimens] corner tokens. */
val Map2DroneShapes = Shapes(
    extraSmall = RoundedCornerShape(Dimens.cornerSm),
    small = RoundedCornerShape(Dimens.cornerSm),
    medium = RoundedCornerShape(Dimens.cornerMd),
    large = RoundedCornerShape(Dimens.cornerLg),
    extraLarge = RoundedCornerShape(24.dp),
)
