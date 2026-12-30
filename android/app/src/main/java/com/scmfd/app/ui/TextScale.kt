package com.scmfd.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

const val TEXT_SIZE_MIN_PCT = 90f
const val TEXT_SIZE_MAX_PCT = 150f
const val TEXT_SIZE_DEFAULT_PCT = 100f

/** Default enlargement relative to the previous 1.2.2 sizes. */
const val TEXT_SIZE_BASE_SCALE = 1.18f

/**
 * App text scale multiplies the system font scale, so Android's font-size
 * setting still applies. 100% is the new, larger default.
 *
 * Compose text on Android sizes glyphs from [Density.fontScale], so the
 * multiplier is applied there. [key] restarts the subtree when the slider
 * moves so already-measured text is laid out again.
 */
private class AppTextDensity(
    private val base: Density,
    private val scale: Float
) : Density by base {
    override val fontScale: Float get() = base.fontScale * scale
}

@Composable
fun ProvideAppTextScale(textSizePct: Float, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val user = (textSizePct / 100f).coerceIn(TEXT_SIZE_MIN_PCT / 100f, TEXT_SIZE_MAX_PCT / 100f)
    val scale = TEXT_SIZE_BASE_SCALE * user
    CompositionLocalProvider(LocalDensity provides AppTextDensity(base, scale)) {
        key(scale) { content() }
    }
}
