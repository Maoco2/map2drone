package com.map2drone.flight.ui.splash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.map2drone.flight.ui.components.Map2DroneBrand
import com.map2drone.flight.ui.components.PrimaryButton
import com.map2drone.flight.ui.theme.Dimens
import com.map2drone.flight.ui.theme.LocalMap2DroneColors

/**
 * Fase 14B.1 — entry/splash screen: navy background, centered Map2Drone logo +
 * wordmark + "PLAN • MAP • FLY" tagline and a "Comenzar" action. No complex
 * animation.
 */
@Composable
fun SplashScreen(
    onStart: () -> Unit,
) {
    val colors = LocalMap2DroneColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Dimens.spacingXl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(Dimens.spacingXxl))
            Map2DroneBrand(logoSize = 120.dp)
            Spacer(Modifier.height(Dimens.spacingXxl))
            Text(
                "Fotogrametría y topografía de precisión",
                fontSize = 14.sp,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(Dimens.spacingXxl))
            PrimaryButton(
                text = "Comenzar",
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            )
        }
    }
}
