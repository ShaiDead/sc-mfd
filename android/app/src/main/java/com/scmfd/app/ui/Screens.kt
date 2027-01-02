package com.scmfd.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scmfd.app.data.*
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OnFootScreen(state: MfdUiState, onTrigger: (String, Int?) -> Unit) {
    val actor = state.telemetry.actor
    if (actor == null) {
        EmptyStatePanel("Waiting for player telemetry (in menu or disconnected)…")
        return
    }
    val hpColor = when (state.healthAlert) {
        HealthAlertLevel.CRITICAL -> HudColors.Red
        HealthAlertLevel.WARNING -> HudColors.Amber
        HealthAlertLevel.NONE -> HudColors.Green
    }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Left column: Vitals & Suit Environment
        HudPanel(
            title = "Vitals & Suit Telemetry",
            borderColor = if (state.healthAlert != HealthAlertLevel.NONE) hpColor else HudColors.Line,
            modifier = Modifier.weight(1.1f).fillMaxHeight(),
            trailing = {
                Text(
                    actor.locomotion,
                    color = HudColors.Accent,
                    fontSize = 11.1.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        ) {
            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SegmentedProgressBar("Health (HP)", actor.healthPct, hpColor, alert = state.healthAlert != HealthAlertLevel.NONE, compact = true)
                SegmentedProgressBar("Oxygen (O2)", actor.oxygenPct, if (actor.oxygenPct < 30f) HudColors.Red else HudColors.Blue, compact = true)
                SegmentedProgressBar("Hunger", actor.hungerPct, if (actor.hungerPct < 25f) HudColors.Amber else HudColors.Accent, compact = true)
                SegmentedProgressBar("Thirst", actor.thirstPct, if (actor.thirstPct < 25f) HudColors.Amber else HudColors.Blue, compact = true)

                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    InlineMetric("Heart Rate", actor.heartRate.roundToInt().toString() + " BPM", if (actor.heartRate > 110f) HudColors.Red else HudColors.Text, Modifier.weight(1f))
                    InlineMetric("Body Temp", "%.1f °C".format(actor.bodyTempC), HudColors.Text, Modifier.weight(1f))
                    InlineMetric("Gravity", "%.2f G".format(actor.gravity), HudColors.Text, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    InlineMetric("Ext Temp", "%.1f °C".format(actor.externalTempC), HudColors.Text, Modifier.weight(1f))
                    InlineMetric("Atmo", if (actor.breathable) "BREATHABLE" else "VACUUM/TOXIC", if (actor.breathable) HudColors.Green else HudColors.Red, Modifier.weight(1f))
                    InlineMetric("Radiation", "%.2f".format(actor.radiation), if (actor.radiation > 1f) HudColors.Amber else HudColors.Dim, Modifier.weight(1f))
                }
            }
        }

        // Right column: Status, Contract, Quick Player Controls
        Column(modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HudPanel(
                title = "Status & Location",
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                trailing = {
                    Text(
                        if (actor.armisticeZone) "ARMISTICE" else "WEAPONS FREE",
                        color = if (actor.armisticeZone) HudColors.Green else HudColors.Amber,
                        fontSize = 11.1.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            ) {
                Text(
                    actor.location.ifBlank { "Unknown Location" },
                    color = HudColors.Text,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    val uecFmt = NumberFormat.getIntegerInstance(Locale.US).format(actor.uecBalance)
                    MetricChip("aUEC", uecFmt, HudColors.Accent, Modifier.weight(1.2f), compact = true)
                    MetricChip("CrimeStat", "CS " + actor.crimeStat, if (actor.crimeStat > 0) HudColors.Red else HudColors.Green, Modifier.weight(0.7f), compact = true)
                    MetricChip("Jurisdiction", actor.jurisdiction ?: "Unmonitored", HudColors.Text, Modifier.weight(1f), compact = true)
                }
            }

            HudPanel(title = "Quick Suit Actions", compact = true, modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    HudActionButton("mobiGlas", modifier = Modifier.weight(1f)) { onTrigger("mobiglas", null) }
                    HudActionButton("StarMap", modifier = Modifier.weight(1f)) { onTrigger("v_starmap", null) }
                    HudActionButton("Flashlight", modifier = Modifier.weight(1f)) { onTrigger("toggle_flashlight", null) }
                    HudActionButton("Helmet", modifier = Modifier.weight(1f)) { onTrigger("toggleEquipHelmet", null) }
                    HudActionButton("Wipe Visor", modifier = Modifier.weight(1f)) { onTrigger("visor_wipe", null) }
                }
            }
            HudPanel(title = "Tracked Contract", compact = true, modifier = Modifier.fillMaxWidth()) {
                val c = actor.contract
                if (c == null) {
                    Text("No active contract tracked.", color = HudColors.Dim, fontSize = 12.sp)
                } else {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column {
                            Text(c.title, color = HudColors.Text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (c.giver.isNotBlank()) {
                                Text(c.giver, color = HudColors.Accent, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(c.objective.ifBlank { "In progress" }, color = HudColors.Dim, fontSize = 11.1.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(4.dp))
                        val pct = if (c.total > 0) (c.completed.toFloat() / c.total.toFloat()) * 100f else 0f
                        SegmentedProgressBar("Objectives", pct, HudColors.Accent, rightText = c.completed.toString() + "/" + c.total, compact = true)
                    }
                }
            }

        }
    }
}

@Composable
fun ShipScreen(state: MfdUiState, onTrigger: (String, Int?) -> Unit) {
    val v = state.telemetry.vehicle
    val actor = state.telemetry.actor
    if (v == null) {
        EmptyStatePanel("Not seated in a ship. Enter a pilot seat (or toggle Seat in Settings Demo) to view Ship MFD.")
        return
    }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Left: Shields per side % + Hull % + Annunciators
        HudPanel(
            title = "Shields & Hull",
            modifier = Modifier.weight(0.95f).fillMaxHeight(),
            trailing = {
                Text(
                    "SHD " + v.shieldPct.roundToInt() + "%",
                    color = shieldColor(v.shieldPct),
                    fontSize = 11.1.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    v.name.ifBlank { "Unknown Vessel" },
                    color = HudColors.Text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ShieldQuadrantHud(
                    overallPct = v.shieldPct,
                    faces = v.shieldFaces,
                    modifier = Modifier.fillMaxWidth()
                )
                SegmentedProgressBar(
                    "Hull Integrity",
                    v.hullPct,
                    if (v.hullPct < 35f) HudColors.Red else if (v.hullPct < 65f) HudColors.Amber else HudColors.Green
                )
                if (actor != null) {
                    SegmentedProgressBar(
                        "Pilot HP",
                        actor.healthPct,
                        when (state.healthAlert) {
                            HealthAlertLevel.CRITICAL -> HudColors.Red
                            HealthAlertLevel.WARNING -> HudColors.Amber
                            HealthAlertLevel.NONE -> HudColors.Green
                        },
                        alert = state.healthAlert != HealthAlertLevel.NONE
                    )
                }
                if (v.warnings.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        v.warnings.take(5).forEach { w ->
                            Text(
                                w,
                                color = HudColors.Bg,
                                fontSize = 11.1.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(HudColors.Red)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Center: Flight Instruments + Fuel + Quantum Travel
        Column(modifier = Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HudPanel(
                title = "Flight Instruments",
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                trailing = {
                    Text(
                        v.masterMode,
                        color = if (v.masterMode == "SCM") HudColors.Accent else HudColors.Blue,
                        fontSize = 11.1.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricChip("Speed", v.speed.roundToInt().toString() + " m/s", HudColors.Accent, Modifier.weight(1f), compact = true)
                    MetricChip("Altitude", (v.altitude?.roundToInt()?.toString() ?: "SPACE") + (if (v.altitude != null) " m" else ""), HudColors.Text, Modifier.weight(1f), compact = true)
                    MetricChip("Heading", "%03d°".format(v.heading.roundToInt() % 360), HudColors.Text, Modifier.weight(0.8f), compact = true)
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricChip("V-Speed", "%+.1f".format(v.verticalSpeed), HudColors.Text, Modifier.weight(1f), compact = true)
                    MetricChip("G-Force", v.gForce?.let { "%.1f G".format(it) } ?: "—", if ((v.gForce ?: 0f) > 5f) HudColors.Amber else HudColors.Text, Modifier.weight(1f), compact = true)
                    MetricChip("Gear", v.gear, if (v.gear == "DEPLOYED") HudColors.Green else HudColors.Dim, Modifier.weight(1f), compact = true)
                }
                Spacer(Modifier.height(5.dp))
                SegmentedProgressBar("Hydrogen Fuel", v.hydrogenPct, if (v.hydrogenPct < 20f) HudColors.Red else HudColors.Accent, compact = true)
                Spacer(Modifier.height(4.dp))
                SegmentedProgressBar("Quantum Fuel", v.quantumFuelPct ?: 0f, HudColors.Blue, rightText = v.quantumFuelPct?.let { it.roundToInt().toString() + "%" } ?: "N/A", compact = true)
                Spacer(Modifier.height(4.dp))
                SegmentedProgressBar("Thruster Boost", v.boostPct, if (v.boostEngaged) HudColors.Amber else HudColors.Green, compact = true)
            }

            HudPanel(
                title = "Quantum Drive",
                compact = true,
                modifier = Modifier.fillMaxWidth(),
                trailing = {
                    Text(
                        v.qtState,
                        color = if (v.qtState == "TRAVELING" || v.qtState == "ALIGNING") HudColors.Blue else HudColors.Dim,
                        fontSize = 11.1.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            ) {
                val spoolPct = ((v.qtSpoolPct + v.qtCalibrationPct) / 2f).coerceIn(0f, 100f).roundToInt()
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1.8f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(HudColors.Panel2)
                            .border(1.dp, HudColors.Blue, RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ETA",
                            color = HudColors.Text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                        QuantumEtaValue(
                            text = v.qtEtaSeconds?.let { it.roundToInt().toString() + "s" } ?: "—",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(0.8f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(HudColors.Panel2)
                            .border(1.dp, HudColors.Line, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        FitLine(
                            text = "SPOOL",
                            color = HudColors.Text,
                            fontSize = 11.1.sp,
                            fontFamily = FontFamily.Monospace,
                            minScale = 0.25f
                        )
                        FitLine(
                            text = "$spoolPct%",
                            color = HudColors.Blue,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            minScale = 0.25f
                        )
                    }
                }
            }
        }

        // Right: Quick Ship Controls (taps only, no macros)
        HudPanel(title = "Cockpit Quick Controls", modifier = Modifier.weight(1.05f).fillMaxHeight()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("Flight Ready", active = v.powerOn && v.enginesOn, accentColor = HudColors.Green, modifier = Modifier.weight(1f)) { onTrigger("v_flightready", null) }
                    HudActionButton("Master Mode", active = v.masterMode == "NAVIGATION", accentColor = HudColors.Blue, modifier = Modifier.weight(1f)) { onTrigger("v_master_mode_cycle", null) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("Power", active = v.powerOn, modifier = Modifier.weight(1f)) { onTrigger("v_power_toggle", null) }
                    HudActionButton("Engines", active = v.enginesOn, modifier = Modifier.weight(1f)) { onTrigger("v_power_toggle_thrusters", null) }
                    HudActionButton("Shields", active = v.shieldsOn, modifier = Modifier.weight(1f)) { onTrigger("v_power_toggle_shields", null) }
                }
                val ind = state.shipIndicators
                val lockAction = ShipControlResolver.resolvePortLockAction()
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("Weapons", active = v.weaponsOn, accentColor = HudColors.Amber, modifier = Modifier.weight(1f)) { onTrigger("v_power_toggle_weapons", null) }
                    HudActionButton("Gear", active = ind.gear, badge = ind.quickControlBadge("Gear"), accentColor = HudColors.Green, modifier = Modifier.weight(1f)) { onTrigger("v_toggle_landing_system", null) }
                    HudActionButton("VTOL", active = ind.vtol, badge = ind.quickControlBadge("VTOL"), modifier = Modifier.weight(1f)) { onTrigger("v_vtol_toggle", null) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("Doors", active = ind.doorsOpen, badge = ind.quickControlBadge("Doors"), modifier = Modifier.weight(1f)) { onTrigger("v_toggle_all_doors", null) }
                    HudActionButton("Ports", active = ind.portsLocked, badge = ind.quickControlBadge("Ports"), modifier = Modifier.weight(1f)) { onTrigger(lockAction, null) }
                    HudActionButton("Lights", active = v.lightsOn, accentColor = HudColors.Amber, modifier = Modifier.weight(1f)) { onTrigger("v_lights", null) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("QT Engage", active = v.qtState == "ALIGNING" || v.qtState == "TRAVELING", accentColor = HudColors.Blue, modifier = Modifier.weight(1f)) { onTrigger("v_toggle_qdrive_engagement", null) }
                    HudActionButton("Coupled", active = v.coupled, modifier = Modifier.weight(1f)) { onTrigger("v_ifcs_vector_decoupling_toggle", null) }
                    HudActionButton("Ping", modifier = Modifier.weight(1f)) { onTrigger("v_invoke_ping", 1400) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HudActionButton("ATC Call", modifier = Modifier.weight(1f)) { onTrigger("v_atc_request", null) }
                    HudActionButton("G-Safe", active = v.gSafe, modifier = Modifier.weight(1f)) { onTrigger("v_ifcs_toggle_gforce_safety", null) }
                    HudActionButton("Spd Lim", active = v.speedLimiter, modifier = Modifier.weight(1f)) { onTrigger("v_ifcs_speed_limiter_toggle", null) }
                }
            }
        }
    }
}

@Composable
private fun QuantumEtaValue(text: String, modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier.clipToBounds(),
        content = {
            Text(
                text = text,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false
            )
        }
    ) { measurables, constraints ->
        val placeable = measurables.single().measure(Constraints())
        val scale = if (constraints.hasBoundedWidth && placeable.width > constraints.maxWidth)
            constraints.maxWidth.toFloat() / placeable.width else 1f
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        val height = kotlin.math.ceil(placeable.height * scale).toInt()
        layout(width, height) {
            placeable.placeWithLayer(
                x = ((width - placeable.width * scale) / 2f).roundToInt(),
                y = 0
            ) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

@Composable
fun ControlsScreen(state: MfdUiState, onTrigger: (String, Int?) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf("ALL") }

    val nonEmotes = remember(state.actions) {
        state.actions.filter { it.category != "player_emotes" }
    }
    val categories = remember(nonEmotes) {
        listOf("ALL") + nonEmotes.map { it.category }.distinct().sorted()
    }
    val filtered = remember(nonEmotes, query, selectedCat) {
        nonEmotes.filter { a ->
            (selectedCat == "ALL" || a.category == selectedCat) &&
                (query.isBlank() || a.name.contains(query, ignoreCase = true) || ActionLabels.formatName(a.name).contains(query, ignoreCase = true))
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search " + nonEmotes.size + " official actions…", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.width(240.dp).height(48.dp)
            )
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    val label = if (cat == "ALL") "All" else ActionLabels.formatCategory(cat)
                    FilterChip(
                        selected = selectedCat == cat,
                        onClick = { selectedCat = cat },
                        label = { Text(label, fontSize = 11.1.sp) }
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 152.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.name }) { action ->
                HudActionButton(
                    label = ActionLabels.formatName(action.name),
                    badge = if (action.holdable && action.name != "v_invoke_ping") "HOLD 1.4s" else null,
                    onClick = { onTrigger(action.name, if (action.holdable) 1400 else null) }
                )
            }
        }
    }
}

@Composable
fun EmotesScreen(
    state: MfdUiState,
    onTrigger: (String, Int?) -> Unit,
    onToggleFav: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("All") }

    val emotes = remember(state.actions) {
        state.actions.filter { it.category == "player_emotes" }.sortedBy { it.name }
    }
    val filtered = remember(emotes, query, selectedGroup, state.favoriteEmotes) {
        emotes.filter { e ->
            val matchGroup = when (selectedGroup) {
                "All" -> true
                "Favorites" -> state.favoriteEmotes.contains(e.name)
                else -> EmoteGroups.groupOf(e.name) == selectedGroup
            }
            matchGroup && (query.isBlank() || EmoteGroups.displayLabel(e.name).contains(query, ignoreCase = true))
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search " + emotes.size + " emotes…", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.width(220.dp).height(48.dp)
            )
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EmoteGroups.allCategories.forEach { grp ->
                    FilterChip(
                        selected = selectedGroup == grp,
                        onClick = { selectedGroup = grp },
                        label = { Text(grp, fontSize = 11.1.sp) }
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 136.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(filtered, key = { it.name }) { emote ->
                val isFav = state.favoriteEmotes.contains(emote.name)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(HudColors.Panel)
                        .border(1.dp, if (isFav) HudColors.Amber.copy(alpha = 0.7f) else HudColors.Line, RoundedCornerShape(6.dp))
                        .clickable { onTrigger(emote.name, null) }
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                EmoteGroups.groupOf(emote.name).uppercase(),
                                color = HudColors.Accent,
                                fontSize = 11.1.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Icon(
                                imageVector = if (isFav) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = "Favorite",
                                tint = if (isFav) HudColors.Amber else HudColors.Dim,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { onToggleFav(emote.name) }
                            )
                        }
                        Text(
                            EmoteGroups.displayLabel(emote.name),
                            color = HudColors.Text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            emote.name,
                            color = HudColors.Dim,
                            fontSize = 11.1.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LogScreen(state: MfdUiState) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    HudPanel(title = "Telemetry, Actions & Game.log Feed", modifier = Modifier.fillMaxSize()) {
        if (state.logs.isEmpty()) {
            Text("No events recorded yet.", color = HudColors.Dim, fontSize = 12.sp)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxSize()) {
                items(state.logs) { entry ->
                    val col = when (entry.level) {
                        "crit" -> HudColors.Red
                        "warn" -> HudColors.Amber
                        else -> HudColors.Text
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(HudColors.Panel2)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(fmt.format(Date(entry.timestampMs)), color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                        Text("[" + entry.source.uppercase() + "]", color = HudColors.Accent, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                        Text(entry.message, color = col, fontSize = 11.1.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    state: MfdUiState,
    vm: MfdViewModel,
    onOpenQrScanner: () -> Unit
) {
    var manualQr by remember { mutableStateOf("") }
    val s = state.settings

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Left: Pairing & Demo Mode
        HudPanel(title = "PC Companion Pairing & Demo", modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Demo Mode (Simulated Data)", color = HudColors.Text, fontSize = 12.sp)
                    Switch(checked = s.demoMode, onCheckedChange = { v -> vm.updateSettings { it.copy(demoMode = v) } })
                }

                if (s.demoMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        HudActionButton("Toggle Seat", modifier = Modifier.weight(1f)) { vm.demoToggleSeat() }
                        HudActionButton("HP 42% (Warn)", accentColor = HudColors.Amber, modifier = Modifier.weight(1f)) { vm.demoSetHealth(42f) }
                        HudActionButton("HP 18% (Crit)", accentColor = HudColors.Red, modifier = Modifier.weight(1f)) { vm.demoSetHealth(18f) }
                        HudActionButton("HP 95%", accentColor = HudColors.Green, modifier = Modifier.weight(1f)) { vm.demoSetHealth(95f) }
                    }
                }

                HorizontalDivider(color = HudColors.Line)

                val p = state.pairing
                if (p != null) {
                    Text("Paired PC: " + p.host + ":" + p.port, color = HudColors.Accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text("Pinned Cert SHA-256: " + p.fingerprint.take(20) + "…", color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.reconnect() }) { Text("Reconnect") }
                        OutlinedButton(onClick = { vm.forgetPairing() }) { Text("Forget Pairing") }
                    }
                } else {
                    Text("No PC Companion paired yet.", color = HudColors.Dim, fontSize = 12.sp)
                }

                Button(
                    onClick = onOpenQrScanner,
                    colors = ButtonDefaults.buttonColors(containerColor = HudColors.Accent, contentColor = HudColors.Bg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Scan Pairing QR Code", fontWeight = FontWeight.Bold)
                }

                OutlinedTextField(
                    value = manualQr,
                    onValueChange = { manualQr = it },
                    label = { Text("Or paste manual pairing JSON", fontSize = 11.1.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (manualQr.isNotBlank()) {
                    Button(onClick = { if (vm.pairFromQrJson(manualQr)) manualQr = "" }) {
                        Text("Pair with JSON")
                    }
                }
            }
        }

        // Right: HP Alert Thresholds & Display/Security
        HudPanel(title = "Alerts, Display & Security", modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Text size: " + s.textSizePct.roundToInt() + "%", color = HudColors.Accent, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Slider(
                    value = s.textSizePct,
                    onValueChange = { v -> vm.updateSettings { it.copy(textSizePct = v.coerceIn(90f, 150f)) } },
                    valueRange = 90f..150f
                )

                Text("HP Warning Threshold: " + s.warningHpPct.roundToInt() + "%", color = HudColors.Amber, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Slider(
                    value = s.warningHpPct,
                    onValueChange = { v -> vm.updateSettings { it.copy(warningHpPct = v.coerceAtLeast(it.criticalHpPct + 5f)) } },
                    valueRange = 20f..85f
                )

                Text("HP Critical Threshold: " + s.criticalHpPct.roundToInt() + "%", color = HudColors.Red, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Slider(
                    value = s.criticalHpPct,
                    onValueChange = { v -> vm.updateSettings { it.copy(criticalHpPct = v.coerceAtMost(it.warningHpPct - 5f)) } },
                    valueRange = 10f..60f
                )

                SettingToggle("Haptic Feedback & Alert Vibration", s.hapticsEnabled) { v -> vm.updateSettings { it.copy(hapticsEnabled = v) } }
                SettingToggle("CrimeStat Change Alerts", s.crimeStatAlerts) { v -> vm.updateSettings { it.copy(crimeStatAlerts = v) } }
                SettingToggle("Entering / Leaving Armistice Alerts", s.armisticeAlerts) { v -> vm.updateSettings { it.copy(armisticeAlerts = v) } }
                SettingToggle("Quantum Arrival Vibration / Flash", s.quantumArrivalAlerts) { v -> vm.updateSettings { it.copy(quantumArrivalAlerts = v) } }
                SettingToggle("Landing Gear-Up Vibration / Flash", s.landingAlerts) { v -> vm.updateSettings { it.copy(landingAlerts = v) } }
                SettingToggle("Screen Flash", s.screenFlashEnabled) { v -> vm.updateSettings { it.copy(screenFlashEnabled = v) } }
                Text("Landing warning altitude: " + s.landingAltitudeM.roundToInt() + " m", color = HudColors.Amber, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Slider(
                    value = s.landingAltitudeM,
                    onValueChange = { v -> vm.updateSettings { it.copy(landingAltitudeM = v) } },
                    valueRange = 20f..1000f
                )
                Note("Alert sounds play only on the PC companion. This phone vibrates and can flash the screen.")
                SettingToggle("Keep Screen On", s.keepScreenOn) { v -> vm.updateSettings { it.copy(keepScreenOn = v) } }
                SettingToggle("Auto-Switch On Foot / Ship", s.autoSwitchScreen) { v -> vm.updateSettings { it.copy(autoSwitchScreen = v) } }
                SettingToggle("Biometric / PIN Lock on Launch", s.biometricLock) { v -> vm.updateSettings { it.copy(biometricLock = v) } }

                Text(
                    "SC MFD v1.2.0 — Unofficial community companion app. Not affiliated with Cloud Imperium Games.",
                    color = HudColors.Dim,
                    fontSize = 11.1.sp
                )
            }
        }
    }
}

@Composable
private fun SettingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = HudColors.Text, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun EmptyStatePanel(message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HudPanel {
            Text(message, color = HudColors.Dim, fontSize = 13.sp)
        }
    }
}
