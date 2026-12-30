package com.scmfd.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.scmfd.app.data.HealthAlertLevel
import kotlin.math.roundToInt

object HudColors {
    val Bg = Color(0xFF070B12)
    val Panel = Color(0xFF101926)
    val Panel2 = Color(0xFF162233)
    val Line = Color(0xFF243447)
    val Text = Color(0xFFE8F0F8)
    val Dim = Color(0xFF8EA0B6)
    val Accent = Color(0xFF4FD1C5)
    val AccentSoft = Color(0x244FD1C5)
    val Amber = Color(0xFFF2B84B)
    val AmberSoft = Color(0x29F2B84B)
    val Red = Color(0xFFFF5D5D)
    val RedSoft = Color(0x33FF5D5D)
    val Green = Color(0xFF5FD18B)
    val Blue = Color(0xFF6AA8FF)
}

private val ScMfdColorScheme = darkColorScheme(
    primary = HudColors.Accent,
    secondary = HudColors.Blue,
    background = HudColors.Bg,
    surface = HudColors.Panel,
    error = HudColors.Red,
    onPrimary = HudColors.Bg,
    onBackground = HudColors.Text,
    onSurface = HudColors.Text
)

@Composable
fun ScMfdTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ScMfdColorScheme, content = content)
}

@Composable
fun HudPanel(
    title: String? = null,
    modifier: Modifier = Modifier,
    borderColor: Color = HudColors.Line,
    compact: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = HudColors.Panel,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(if (compact) 7.dp else 10.dp)) {
            if (title != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = if (compact) 4.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FitLine(
                        text = title.uppercase(),
                        color = HudColors.Accent,
                        fontSize = 11.1.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    trailing?.invoke()
                }
            }
            content()
        }
    }
}

@Composable
fun SegmentedProgressBar(
    label: String,
    pct: Float,
    color: Color = HudColors.Accent,
    rightText: String? = null,
    alert: Boolean = false,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val clamped = pct.coerceIn(0f, 100f)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = if (compact) 2.dp else 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label.uppercase(),
                color = HudColors.Dim,
                fontSize = 11.1.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = rightText ?: (clamped.roundToInt().toString() + "%"),
                color = if (alert) color else HudColors.Text,
                fontSize = if (compact) 11.1.sp else 11.sp,
                maxLines = 1,
                softWrap = false,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 8.dp else 10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF0A111C))
                .border(1.dp, HudColors.Line, RoundedCornerShape(3.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped / 100f)
                    .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.55f), color)))
            )
            Row(modifier = Modifier.fillMaxSize()) {
                repeat(4) { idx ->
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        if (idx > 0) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(HudColors.Bg.copy(alpha = 0.75f))
                                    .align(Alignment.CenterStart)
                            )
                        }
                    }
                }
            }
        }
    }
}

fun shieldColor(pct: Float): Color = when {
    pct < 25f -> HudColors.Red
    pct < 55f -> HudColors.Amber
    else -> HudColors.Accent
}

@Composable
fun ShieldQuadrantHud(
    overallPct: Float,
    faces: List<Float>,
    modifier: Modifier = Modifier
) {
    val front = faces.getOrElse(0) { overallPct }
    val back = faces.getOrElse(1) { overallPct }
    val left = faces.getOrElse(2) { overallPct }
    val right = faces.getOrElse(3) { overallPct }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        ShieldFaceLabel("F " + front.roundToInt() + "%", shieldColor(front))
        Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(96.dp)) {
            val pad = 12.dp.toPx()
            val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
            val topLeft = Offset(pad, pad)
            val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)

            // Front arc (top: 230..310)
            drawArc(shieldColor(front).copy(alpha = 0.18f), 232f, 76f, false, topLeft, arcSize, style = stroke)
            drawArc(shieldColor(front), 232f, 76f * (front / 100f).coerceIn(0f, 1f), false, topLeft, arcSize, style = stroke)

            // Right arc (322..38)
            drawArc(shieldColor(right).copy(alpha = 0.18f), 322f, 76f, false, topLeft, arcSize, style = stroke)
            drawArc(shieldColor(right), 322f, 76f * (right / 100f).coerceIn(0f, 1f), false, topLeft, arcSize, style = stroke)

            // Back arc (52..128)
            drawArc(shieldColor(back).copy(alpha = 0.18f), 52f, 76f, false, topLeft, arcSize, style = stroke)
            drawArc(shieldColor(back), 52f, 76f * (back / 100f).coerceIn(0f, 1f), false, topLeft, arcSize, style = stroke)

            // Left arc (142..218)
            drawArc(shieldColor(left).copy(alpha = 0.18f), 142f, 76f, false, topLeft, arcSize, style = stroke)
            drawArc(shieldColor(left), 142f, 76f * (left / 100f).coerceIn(0f, 1f), false, topLeft, arcSize, style = stroke)

            // Original minimalist ship silhouette
            val cx = size.width / 2f
            val cy = size.height / 2f
            val ship = Path().apply {
                moveTo(cx, cy - 28.dp.toPx())
                lineTo(cx + 10.dp.toPx(), cy - 6.dp.toPx())
                lineTo(cx + 26.dp.toPx(), cy + 12.dp.toPx())
                lineTo(cx + 10.dp.toPx(), cy + 16.dp.toPx())
                lineTo(cx + 6.dp.toPx(), cy + 25.dp.toPx())
                lineTo(cx - 6.dp.toPx(), cy + 25.dp.toPx())
                lineTo(cx - 10.dp.toPx(), cy + 16.dp.toPx())
                lineTo(cx - 26.dp.toPx(), cy + 12.dp.toPx())
                lineTo(cx - 10.dp.toPx(), cy - 6.dp.toPx())
                close()
            }
            drawPath(ship, color = HudColors.Panel2)
            drawPath(ship, color = HudColors.Accent.copy(alpha = 0.8f), style = Stroke(width = 1.6.dp.toPx()))
        }

        }
        ShieldFaceLabel("B " + back.roundToInt() + "%", shieldColor(back))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShieldFaceLabel("L " + left.roundToInt() + "%", shieldColor(left))
            ShieldFaceLabel("R " + right.roundToInt() + "%", shieldColor(right))
        }
    }
}

@Composable
private fun ShieldFaceLabel(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 11.1.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        maxLines = 1,
        softWrap = false
    )
}

@Composable
fun HudActionButton(
    label: String,
    active: Boolean = false,
    badge: String? = null,
    accentColor: Color = HudColors.Accent,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (active) accentColor.copy(alpha = 0.20f) else HudColors.Panel2
    val border = if (active) accentColor else HudColors.Line
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 16.dp, height = 3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (active) accentColor else HudColors.Line)
                )
                if (badge != null) {
                    Text(
                        text = badge,
                        color = HudColors.Amber,
                        fontSize = 11.1.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            FitLine(
                text = label,
                color = if (active) HudColors.Text else HudColors.Text.copy(alpha = 0.88f),
                fontSize = 11.1.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun MetricChip(
    label: String,
    value: String,
    valueColor: Color = HudColors.Text,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(HudColors.Panel2)
            .border(1.dp, HudColors.Line, RoundedCornerShape(4.dp))
            .padding(horizontal = if (compact) 6.dp else 8.dp, vertical = if (compact) 3.dp else 5.dp)
    ) {
        FitLine(label.uppercase(), HudColors.Dim, 11.1.sp, modifier = Modifier.fillMaxWidth(), fontFamily = FontFamily.Monospace)
        FitLine(
            text = value,
            color = valueColor,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.fillMaxWidth()
        )
    }
}


@Composable
fun InlineMetric(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(HudColors.Panel2)
            .border(1.dp, HudColors.Line, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FitLine(label.uppercase(), HudColors.Dim, 11.1.sp, modifier = Modifier.weight(1f, fill = false), fontFamily = FontFamily.Monospace)
        FitLine(value, valueColor, 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f, fill = false))
    }
}

@Composable
fun HealthAlertBanner(level: HealthAlertLevel, healthPct: Float, modifier: Modifier = Modifier) {
    if (level == HealthAlertLevel.NONE) return
    val col = if (level == HealthAlertLevel.CRITICAL) HudColors.Red else HudColors.Amber
    val text = if (level == HealthAlertLevel.CRITICAL)
        "CRITICAL HP " + healthPct.roundToInt() + "% — SEEK MEDICAL"
    else
        "LOW HP WARNING (" + healthPct.roundToInt() + "%)"

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(col.copy(alpha = 0.94f))
            .padding(horizontal = 10.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = HudColors.Bg,
            fontSize = 11.1.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun HealthAlertOverlay(level: HealthAlertLevel, healthPct: Float, showBanner: Boolean = true) {
    if (level == HealthAlertLevel.NONE) return
    val infinite = rememberInfiniteTransition(label = "hpAlert")
    val alpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (level == HealthAlertLevel.CRITICAL) 500 else 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    val col = if (level == HealthAlertLevel.CRITICAL) HudColors.Red else HudColors.Amber

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .border(
                    width = if (level == HealthAlertLevel.CRITICAL) 4.dp else 2.dp,
                    color = col.copy(alpha = alpha)
                )
        )
        if (showBanner) {
            HealthAlertBanner(
                level = level,
                healthPct = healthPct,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp, start = 120.dp, end = 12.dp)
            )
        }
    }
}


@Composable
fun FitLine(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    minScale: Float = 0.45f
) {
    var scale by remember(text, fontSize) { mutableStateOf(1f) }
    Text(
        text = text,
        color = color,
        fontSize = fontSize * scale,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier,
        onTextLayout = { result ->
            if ((result.didOverflowWidth || result.hasVisualOverflow) && scale > minScale) {
                scale = (scale * 0.9f).coerceAtLeast(minScale)
            }
        }
    )
}
