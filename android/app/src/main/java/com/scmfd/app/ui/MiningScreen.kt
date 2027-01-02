package com.scmfd.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scmfd.app.data.*

private fun plain(n: Double?): String = when {
    null == n -> ""
    n % 1.0 == 0.0 && kotlin.math.abs(n) < 1e15 -> n.toLong().toString()
    else -> n.toString()
}

@Composable
fun MiningScreen(state: MfdUiState, vm: MfdViewModel) {
    val data = state.miningData
    if (data == null || data.ores.isEmpty() || data.methods.isEmpty()) {
        Box(Modifier.fillMaxSize()) { Note("Offline mining data could not be loaded.") }
        return
    }
    val saved = state.mining
    val ore = data.ores.firstOrNull { it.name == saved.ore } ?: data.ores.first()
    val station = data.stations.firstOrNull { it.id == saved.stationId }
    val method = data.methods.firstOrNull { it.name == saved.method } ?: data.methods.first()
    val uri = LocalUriHandler.current
    var showSources by remember { mutableStateOf(false) }
    var quality by remember(ore.name) { mutableStateOf("") }
    var compare by remember { mutableStateOf(false) }
    var systemFilter by remember { mutableStateOf("All") }

    fun key(kind: String, scope: String) = kind + ":" + scope
    fun value(kind: String, scope: String): String? = saved.values[key(kind, scope)]
    fun setValue(kind: String, scope: String, text: String?) {
        vm.updateMining { m ->
            val k = key(kind, scope)
            m.copy(values = if (text == null) m.values - k else m.values + (k to text))
        }
    }

    val refinedText = value("refined", ore.name) ?: plain(ore.refinedPrice)
    val rawText = value("raw", ore.name) ?: plain(ore.rawPrice)
    val yieldText = value("yield", method.name) ?: plain(method.yieldPct)
    val timeText = value("time", method.name) ?: ""
    val costText = value("cost", method.name) ?: ""
    val stationKey = (station?.id ?: "") + "/" + ore.name
    val sourcedBonus = station?.bonuses?.get(ore.name)
    val bonusText = if (station == null) "" else value("bonus", stationKey) ?: plain(sourcedBonus?.percent)

    fun optionalInvalid(s: String) = s.isNotBlank() && MiningCalculator.parse(s) == null
    val quantity = MiningCalculator.parse(saved.rawScu)
    val input = if (quantity == null || listOf(refinedText, rawText, timeText, costText, bonusText).any { optionalInvalid(it) }) null
    else MiningCalculator.parse(yieldText)?.let { y ->
        MiningInput(
            rawScu = quantity,
            yieldPct = y,
            stationBonusPct = MiningCalculator.parse(bonusText),
            refinedPrice = MiningCalculator.parse(refinedText),
            rawPrice = MiningCalculator.parse(rawText),
            minutesPerScu = MiningCalculator.parse(timeText),
            costPerScu = MiningCalculator.parse(costText)
        )
    }
    val result = input?.let { MiningCalculator.calculate(it) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(data.label + " · offline", color = HudColors.Amber, fontSize = 11.1.sp, modifier = Modifier.weight(1f))
            SmallAction("Sources") { showSources = true }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HudPanel(title = "Mining & refinery calculator", compact = true, modifier = Modifier.weight(1f).fillMaxHeight()) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickerField("Ore", ore.name, data.ores, { it.name },
                            { o -> vm.updateMining { it.copy(ore = o.name) } }, Modifier.weight(1f))
                        NumberField(saved.rawScu, { v -> vm.updateMining { it.copy(rawScu = v) } },
                            "Raw ore (SCU)", Modifier.weight(1f))
                    }
                    PickerField(
                        "Refinery station",
                        station?.let { it.name + " (" + it.system + ")" } ?: "No station selected",
                        listOf(RefineryStation("", "No station selected", "")) + data.stations,
                        { if (it.id.isEmpty()) it.name else it.name + " (" + it.system + ")" },
                        { s -> vm.updateMining { it.copy(stationId = s.id) } },
                        Modifier.fillMaxWidth()
                    )
                    PickerField("Refining method", method.name, data.methods, { it.name },
                        { m -> vm.updateMining { it.copy(method = m.name) } }, Modifier.fillMaxWidth())
                    Note("Relative speed: " + method.speed + " · Relative cost: " + method.cost +
                        " · Yield: " + method.yieldRating + " (" + formatNumber(method.yieldPct, 2) + "%)")

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(refinedText, { setValue("refined", ore.name, it) }, "Refined price / SCU", Modifier.weight(1f))
                        NumberField(rawText, { setValue("raw", ore.name, it) }, "Raw price / SCU", Modifier.weight(1f))
                    }
                    if (station != null) {
                        NumberField(bonusText, { setValue("bonus", stationKey, it) }, "Station bonus / penalty (%)",
                            Modifier.fillMaxWidth(), signed = true)
                        Note(
                            if (value("bonus", stationKey) != null) "Using your custom station bonus."
                            else if (sourcedBonus != null) "UEX station bonus last reported " + (sourcedBonus.date ?: "on an unknown date") + "."
                            else "No bonus data for this ore at this station. No bonus is applied unless you enter one."
                        )
                    }

                    Text("Refining estimates", color = HudColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    NumberField(yieldText, { setValue("yield", method.name, it) }, "Base yield (%)", Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(timeText, { setValue("time", method.name, it) }, "Minutes / raw SCU", Modifier.weight(1f))
                        NumberField(costText, { setValue("cost", method.name, it) }, "Cost aUEC / raw SCU", Modifier.weight(1f))
                    }
                    Note("Exact time and cost are not specified by the sources. Enter values from a refinery work order. These editable values are saved separately for each method.")
                    SmallAction("Reset my overrides") { vm.updateMining { it.copy(values = emptyMap()) } }
                }
            }

            HudPanel(
                title = if (compare) "Compare stations" else "Estimated result",
                compact = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                trailing = { SmallAction(if (compare) "Result" else "Compare") { compare = !compare } }
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (compare) {
                        Note("Stations with reported bonuses for " + ore.name + ", using " + method.name + ". Custom station bonuses are included.")
                        val rows = data.stations.mapNotNull { s ->
                            val custom = value("bonus", s.id + "/" + ore.name)
                            val b = if (custom != null) MiningCalculator.parse(custom) else s.bonuses[ore.name]?.percent
                            if (b == null) null else {
                                val r = input?.let { MiningCalculator.calculate(it.copy(stationBonusPct = b)) }
                                if (r == null) null else Triple(s, b, r)
                            }
                        }.sortedByDescending { it.third.refinedScu }
                        if (rows.isEmpty()) Note("No station comparison available for these inputs.")
                        rows.forEach { (s, b, r) ->
                            Surface(
                                onClick = { vm.updateMining { it.copy(stationId = s.id) }; compare = false },
                                color = HudColors.Panel2,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(8.dp)) {
                                    Text(s.name + " (" + s.system + ")", color = HudColors.Text, fontSize = 12.sp)
                                    Note((if (b > 0) "+" else "") + formatNumber(b, 2) + "% · " +
                                        formatNumber(r.refinedScu, 2) + " SCU · " + money(r.grossValue))
                                }
                            }
                        }
                    } else if (result == null) {
                        Text("Enter valid non-negative values. Base yield must be between 0 and 100%.", color = HudColors.Red, fontSize = 12.sp)
                    } else {
                        Text("Best refineries for " + ore.name + " (5.0)", color = HudColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("All", "Stanton", "Pyro", "Nyx").forEach { sys ->
                                FilterChip(
                                    selected = systemFilter == sys,
                                    onClick = { systemFilter = sys },
                                    label = { Text(sys, fontSize = 11.1.sp) }
                                )
                            }
                        }
                        val bestRefineries = MiningCalculator.bestRefineriesForOre(data.stations, ore.name, systemFilter)
                        if (bestRefineries.isEmpty()) {
                            ResultLine("Best refinery", "—")
                            Note("No 5.0 refinery yield bonus data for " + ore.name + (if (systemFilter != "All") " in " + systemFilter else "") + ".")
                        } else {
                            bestRefineries.take(4).forEach { entry ->
                                val bonusSign = if (entry.bonusPct > 0) "+" else ""
                                val bonusColor = when {
                                    entry.bonusPct > 0 -> HudColors.Green
                                    entry.bonusPct < 0 -> HudColors.Red
                                    else -> HudColors.Dim
                                }
                                Surface(
                                    onClick = { vm.updateMining { it.copy(stationId = entry.station.id) } },
                                    color = if (station?.id == entry.station.id) HudColors.Accent.copy(alpha = 0.16f) else HudColors.Panel2,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.station.name, color = HudColors.Text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                            Text(entry.station.system + (entry.date?.let { " · " + it } ?: ""), color = HudColors.Dim, fontSize = 10.5.sp)
                                        }
                                        Text(
                                            bonusSign + formatNumber(entry.bonusPct, 0) + "%",
                                            color = bonusColor,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                            }
                            Note("Tap a refinery to apply it. Source: UEX Corp API (" + data.asOf + ", offline).")
                        }
                        HorizontalDivider(color = HudColors.Line, modifier = Modifier.padding(vertical = 4.dp))
                        ResultLine("Refined amount", formatNumber(result.refinedScu, 2) + " SCU")
                        ResultLine("Refined sale value", money(result.grossValue))
                        ResultLine("Refining cost", if (result.refiningCost == null) "Enter cost" else money(result.refiningCost))
                        ResultLine("Value after refining cost", if (result.netValue == null) "Enter cost" else money(result.netValue))
                        ResultLine("Refining time", result.minutes?.let { formatNumber(it, 1) + " min" } ?: "Enter time")
                        ResultLine("Sell raw", if (result.rawValue == null) "No raw price data" else money(result.rawValue))
                        Note("Refined SCU = raw SCU × method yield × (1 + station bonus). Prices are aUEC per SCU. Confirm the quote at the refinery terminal.")



                        if (station != null && sourcedBonus == null && value("bonus", stationKey) == null)
                            Text("Calculated without an unknown station bonus.", color = HudColors.Amber, fontSize = 11.1.sp)

                        HorizontalDivider(color = HudColors.Line)
                        Text("Ore quality", color = HudColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        if (ore.qualities.isEmpty()) {
                            Note("No quality tiers are sourced for this ore.")
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                ore.qualities.forEach { q ->
                                    FilterChip(
                                        selected = quality == q.value.toString(),
                                        onClick = { quality = q.value.toString() },
                                        label = { Text((if (q.tier == "Perfect") "Perfect" else q.tier) + " " + q.value, fontSize = 11.1.sp) }
                                    )
                                }
                            }
                            NumberField(quality, { quality = it }, "Quality value (optional)", Modifier.fillMaxWidth())
                            if (quality.isNotBlank()) {
                                val q = quality.toIntOrNull()
                                val tier = q?.let { MiningCalculator.qualityTier(ore, it) }
                                Note(if (tier != null) "Community tier: " + tier else "This value does not match a listed quality tier for " + ore.name + ".")
                            }
                            Note("Tiers are community labels, not official game rankings. No quality-based price adjustment is applied; edit the sale price if your buyer offers a different price.")
                        }

                        if (ore.refinedOffers.isNotEmpty()) {
                            HorizontalDivider(color = HudColors.Line)
                            Text("Top reported refined-sale prices", color = HudColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            ore.refinedOffers.forEach { offer ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Note(offer.terminal + "\n" + money(offer.price) + " / SCU · " + (offer.date ?: "date unknown") +
                                        if (offer.quality > 0) " · quality " + offer.quality else "", Modifier.weight(1f))
                                    SmallAction("Use") { setValue("refined", ore.name, plain(offer.price)) }
                                }
                            }
                        }

                        HorizontalDivider(color = HudColors.Line)
                        Text("Compare refining methods", color = HudColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        data.methods.forEach { m ->
                            val overrideYield = value("yield", m.name)
                            val y = if (overrideYield == null) m.yieldPct else MiningCalculator.parse(overrideYield)
                            val r = if (input != null && y != null) MiningCalculator.calculate(input.copy(yieldPct = y)) else null
                            Surface(
                                onClick = { vm.updateMining { it.copy(method = m.name) } },
                                color = if (m.name == method.name) HudColors.AccentSoft else HudColors.Panel2,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(8.dp)) {
                                    Text(m.name, color = HudColors.Text, fontSize = 12.sp)
                                    Note("Speed " + m.speed + " · Cost " + m.cost + " · " +
                                        (r?.let { formatNumber(it.refinedScu, 2) + " SCU · " + money(it.grossValue) } ?: "—"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSources) {
        AlertDialog(
            onDismissRequest = { showSources = false },
            containerColor = HudColors.Panel,
            title = { Text("Mining data sources") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Note(data.label)
                    Note("Community snapshot. Individual UEX entries can be older than the retrieval date. Your own overrides do not change the bundled source data.")
                    data.sources.forEach { s ->
                        TextButton(onClick = { runCatching { uri.openUri(s.url) } }) { Text(s.name, fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSources = false }) { Text("Close") } }
        )
    }
}

private fun money(n: Double?): String = if (n == null) "No price data" else formatNumber(n) + " aUEC"

@Composable
private fun ResultLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = HudColors.Dim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = HudColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}
