package com.scmfd.app.data

import kotlinx.serialization.Serializable

@Serializable data class MiningSource(val name: String, val url: String)
@Serializable data class MiningOffer(val terminal: String, val price: Double, val date: String? = null, val quality: Int = 0)
@Serializable data class MiningQuality(val tier: String, val value: Int)
@Serializable data class MiningOre(
    val name: String,
    val refinedPrice: Double? = null,
    val rawPrice: Double? = null,
    val refinedOffers: List<MiningOffer> = emptyList(),
    val rawOffers: List<MiningOffer> = emptyList(),
    val qualities: List<MiningQuality> = emptyList()
)
@Serializable data class RefineryBonus(val percent: Double, val date: String? = null)
@Serializable data class RefineryStation(
    val id: String,
    val name: String,
    val system: String,
    val bonuses: Map<String, RefineryBonus> = emptyMap()
)
@Serializable data class RefiningMethod(
    val name: String,
    val speed: String,
    val cost: String,
    val yieldRating: String,
    val yieldPct: Double
)
@Serializable data class MiningData(
    val schemaVersion: Int,
    val asOf: String,
    val label: String,
    val sources: List<MiningSource>,
    val ores: List<MiningOre>,
    val stations: List<RefineryStation>,
    val methods: List<RefiningMethod>
)

data class MiningInput(
    val rawScu: Double,
    val yieldPct: Double,
    val stationBonusPct: Double? = null,
    val refinedPrice: Double? = null,
    val rawPrice: Double? = null,
    val minutesPerScu: Double? = null,
    val costPerScu: Double? = null
)

data class MiningResult(
    val refinedScu: Double,
    val grossValue: Double?,
    val refiningCost: Double?,
    val netValue: Double?,
    val rawValue: Double?,
    val minutes: Double?
)

object MiningCalculator {
    fun parse(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    fun calculate(i: MiningInput): MiningResult? {
        if (!i.rawScu.isFinite() || i.rawScu < 0) return null
        if (!i.yieldPct.isFinite() || i.yieldPct !in 0.0..100.0) return null
        val bonus = i.stationBonusPct ?: 0.0
        if (!bonus.isFinite() || bonus < -100 || bonus > 1000) return null
        for (v in listOf(i.refinedPrice, i.rawPrice, i.minutesPerScu, i.costPerScu)) {
            if (v != null && (!v.isFinite() || v < 0)) return null
        }
        val refined = i.rawScu * i.yieldPct / 100.0 * (1.0 + bonus / 100.0)
        val gross = i.refinedPrice?.let { refined * it }
        val cost = i.costPerScu?.let { i.rawScu * it }
        val values = listOfNotNull(refined, gross, cost, i.rawPrice?.times(i.rawScu), i.minutesPerScu?.times(i.rawScu))
        if (values.any { !it.isFinite() }) return null
        return MiningResult(
            refinedScu = refined,
            grossValue = gross,
            refiningCost = cost,
            netValue = if (gross != null && cost != null) gross - cost else null,
            rawValue = i.rawPrice?.let { i.rawScu * it },
            minutes = i.minutesPerScu?.let { i.rawScu * it }
        )
    }

    fun qualityTier(ore: MiningOre, value: Int): String? =
        ore.qualities.firstOrNull { it.value == value }?.tier

    fun bestRefineriesForOre(
        stations: List<RefineryStation>,
        oreName: String,
        systemFilter: String? = null
    ): List<BestRefineryEntry> = stations
        .asSequence()
        .filter { systemFilter.isNullOrBlank() || systemFilter == "All" || it.system.equals(systemFilter, ignoreCase = true) }
        .mapNotNull { st ->
            val bonus = st.bonuses[oreName] ?: return@mapNotNull null
            BestRefineryEntry(station = st, bonusPct = bonus.percent, date = bonus.date)
        }
        .sortedWith(
            compareByDescending<BestRefineryEntry> { it.bonusPct }
                .thenBy { it.station.system }
                .thenBy { it.station.name }
        )
        .toList()
}

data class BestRefineryEntry(
    val station: RefineryStation,
    val bonusPct: Double,
    val date: String? = null
)

@Serializable
data class MiningOverrides(
    val values: Map<String, String> = emptyMap(),
    val ore: String = "",
    val rawScu: String = "32",
    val stationId: String = "",
    val method: String = ""
)
