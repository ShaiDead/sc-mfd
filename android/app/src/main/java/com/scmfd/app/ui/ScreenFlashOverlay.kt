package com.scmfd.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

data class ScreenFlash(
    val id: Long,
    val color: Long,
    val label: String
)

@Composable
fun ScreenFlashOverlay(flash: ScreenFlash?, onFinished: (Long) -> Unit) {
    if (flash == null) return
    // A single, moderate fade avoids repeated brightness changes.
    val alpha = remember(flash.id) { Animatable(0f) }
    LaunchedEffect(flash.id) {
        alpha.animateTo(0.32f, tween(100))
        alpha.animateTo(0f, tween(500))
        delay(20)
        onFinished(flash.id)
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(flash.color.toInt()).copy(alpha = alpha.value))
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center
    ) {
        // Opaque pill so the label stays readable over whatever panel is underneath.
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(HudColors.Panel)
                .border(2.dp, Color(flash.color.toInt()), RoundedCornerShape(8.dp))
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Text(
                flash.label,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
