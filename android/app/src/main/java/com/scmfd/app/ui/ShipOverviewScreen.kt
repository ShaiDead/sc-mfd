package com.scmfd.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scmfd.app.data.FlightCueTracker
import com.scmfd.app.data.ShipControlResolver
import com.scmfd.app.data.ShipOverviewActions
import kotlin.math.roundToInt

@Composable
fun ShipOverviewScreen(state: MfdUiState, onTrigger: (String, Int?) -> Unit) {
    val v = state.telemetry.vehicle
    val qt = state.quantumCountdown
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HudPanel(title = "Ship overview", modifier = Modifier.weight(1.15f).fillMaxHeight()) {
            if (v == null) {
                Note("No ship telemetry. Sit in a ship seat to see doors, port locks, lights, and landing gear.")
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(v.name.ifBlank { "Ship" }, color = HudColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Note(if (v.isLanded) "Landed" else "Not landed")
                    val ind = state.shipIndicators
                    val lockAction = ShipControlResolver.resolvePortLockAction()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OverviewToggle(
                            title = "Doors",
                            value = if (ind.doorsOpenEstimated) (if (ind.doorsOpen) "OPEN (est)" else "CLOSED (est)") else doorLabel(v.doorsOpen),
                            active = ind.doorsOpen,
                            action = ShipOverviewActions.DOORS,
                            allowed = ShipOverviewActions.allowed(state.actions, ShipOverviewActions.DOORS),
                            modifier = Modifier.weight(1f),
                            onTrigger = onTrigger
                        )
                        OverviewToggle(
                            title = "Port Locks",
                            fitText = true,
                            value = if (ind.portsLocked) "LOCKED" else "UNLOCKED",
                            active = ind.portsLocked,
                            action = lockAction,
                            allowed = ShipOverviewActions.allowed(state.actions, lockAction),
                            modifier = Modifier.weight(1f),
                            onTrigger = onTrigger
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OverviewToggle(
                            title = "Lights",
                            value = if (v.lightsOn) "ON" else "OFF",
                            active = v.lightsOn,
                            action = ShipOverviewActions.LIGHTS,
                            allowed = ShipOverviewActions.allowed(state.actions, ShipOverviewActions.LIGHTS),
                            modifier = Modifier.weight(1f),
                            onTrigger = onTrigger
                        )
                        OverviewToggle(
                            title = "Landing gear",
                            value = if (ind.gearEstimated) (if (ind.gear) "DOWN (est)" else "UP (est)") else gearLabel(v.gear),
                            active = ind.gear,
                            action = ShipOverviewActions.GEAR,
                            allowed = ShipOverviewActions.allowed(state.actions, ShipOverviewActions.GEAR),
                            modifier = Modifier.weight(1f),
                            onTrigger = onTrigger
                        )
                    }
                    Note("Tap a tile to toggle it. Only actions currently allowed by the game are enabled.")
                }
            }
        }

        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HudPanel(title = "Quantum travel", compact = true, modifier = Modifier.fillMaxWidth().weight(0.85f)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (!qt.active) {
                        Note("No quantum travel in progress.")
                        Spacer(Modifier.height(4.dp))
                        Note("State: " + qt.state)
                    } else {
                        Text(
                            qt.destination?.takeIf { it.isNotBlank() } ?: "Destination not reported",
                            color = HudColors.Accent,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (qt.traveling) formatEta(qt.remainingSeconds) else "Aligning",
                            color = HudColors.Text,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(Modifier.height(4.dp))
                        Note(if (qt.traveling) "Time to arrival" else "Quantum drive is aligning")
                    }
                }
            }
            HudPanel(
                title = "Landing helper",
                compact = true,
                modifier = Modifier.fillMaxWidth().weight(1.15f),
                borderColor = if (state.landingWarning) HudColors.Red else HudColors.Line
            ) {
                if (v == null) {
                    Note("No ship telemetry.")
                } else {
                    val alt = FlightCueTracker.altitudeOf(v)
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MetricLine("Altitude", alt?.let { formatNumber(it, 0) + " m" } ?: "Unavailable")
                        MetricLine("Speed", formatNumber(v.speed, 0) + " m/s")
                        MetricLine("Gear", gearLabel(v.gear))
                        MetricLine("Warning below", state.settings.landingAltitudeM.roundToInt().toString() + " m, gear up")
                        Spacer(Modifier.height(2.dp))
                        if (state.landingWarning) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(HudColors.Red.copy(alpha = 0.20f))
                                    .border(1.dp, HudColors.Red, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("GEAR UP — LOW ALTITUDE", color = HudColors.Red, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                            }
                        } else {
                            Note(if (v.isLanded) "Landed." else "No landing warning.")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewToggle(
    title: String,
    value: String,
    active: Boolean,
    action: String,
    allowed: Boolean,
    modifier: Modifier,
    onTrigger: (String, Int?) -> Unit,
    fitText: Boolean = false
) {
    val color = if (active) HudColors.Green else HudColors.Accent
    Column(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(HudColors.Panel2)
            .border(1.dp, if (allowed) color else HudColors.Line, RoundedCornerShape(6.dp))
            .alpha(if (allowed) 1f else 0.45f)
            .clickable(enabled = allowed) { onTrigger(action, null) }
            .padding(8.dp)
            .heightIn(min = 68.dp)
    ) {
        if (fitText) {
            FitLine(title.uppercase(), color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth())
        } else {
            Text(title.uppercase(), color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(6.dp))
        if (fitText) {
            FitLine(value, color = HudColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth())
        } else {
            Text(value, color = HudColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Text(if (allowed) "Tap to toggle" else "Action unavailable", color = if (allowed) color else HudColors.Dim, fontSize = 11.1.sp)
    }
}

@Composable
private fun MetricLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = HudColors.Dim, fontSize = 13.sp)
        Text(value, color = HudColors.Text, fontSize = 14.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    }
}

private fun doorLabel(state: String) = when (state) {
    "OPENED" -> "OPEN"
    "CLOSED" -> "CLOSED"
    else -> state
}

private fun gearLabel(state: String) = when (state) {
    "DEPLOYED" -> "DOWN"
    "RETRACTED" -> "UP"
    "DEPLOYING" -> "LOWERING"
    "RETRACTING" -> "RAISING"
    else -> state
}

internal fun formatEta(seconds: Float?): String {
    if (seconds == null || !seconds.isFinite()) return "ETA unavailable"
    val total = seconds.roundToInt().coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "%d:%02d".format(m, s)
}
