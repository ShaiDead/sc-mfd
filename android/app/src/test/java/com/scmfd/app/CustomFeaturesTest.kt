package com.scmfd.app

import com.scmfd.app.data.*
import com.scmfd.app.network.ReconnectPolicy
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.security.cert.CertificateException

class CustomFeaturesTest {
    private val allowed = DefaultActionCatalog.all.map { it.name }.toSet()

    @Test fun layoutExportImportAndPersistencePreservePagesAndButtons() {
        var l = ControlLayouts.defaults()
        l = ControlLayouts.validate(l, allowed)
        l = l.addPage("Custom")
        val page = l.selectedPage().id
        val a = ControlButton(action = "v_lights", label = "Lights", color = 0xFFFF5D5D, icon = "light")
        val b = ControlButton(action = "mobiglas")
        l = l.updatePage(page) { it.copy(buttons = listOf(a, b)) }
        l = l.moveButton(page, b.id, -1)
        assertEquals(listOf(b.id, a.id), l.selectedPage().buttons.map { it.id })
        val restored = ControlLayouts.decode(ControlLayouts.encode(l), allowed)
        assertEquals(l, restored)

        val dir = Files.createTempDirectory("scmfd-test").toFile()
        try {
            val store = JsonFileStore(dir)
            store.write("controls.json", ControlLayouts.encode(l))
            val first = l.pages.first().id
            val moved = l.moveButtonToPage(page, first, a.id)
            store.write("controls.json", ControlLayouts.encode(moved))
            assertEquals(moved, ControlLayouts.decode(store.read("controls.json")!!, allowed))
            assertTrue(moved.pages.first().buttons.contains(a))
            assertFalse(moved.pages.first { it.id == page }.buttons.contains(a))
        } finally {
            dir.deleteRecursively()
        }
        assertFalse(l.deletePage(page).pages.any { it.id == page })
    }

    @Test fun importRejectsUnknownActionsAndInvalidLayouts() {
        val bad = ControlLayout(pages = listOf(ControlPage(name = "Bad", buttons = listOf(ControlButton(action = "rm -rf")))))
        assertThrows(IllegalArgumentException::class.java) { ControlLayouts.decode(ControlLayouts.encode(bad), allowed) }
        assertThrows(IllegalArgumentException::class.java) { ControlLayouts.decode("{}", allowed) }
        val good = ControlLayouts.defaults()
        assertThrows(IllegalArgumentException::class.java) {
            ControlLayouts.decode(ControlLayouts.encode(good.copy(version = 2)), allowed)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ControlLayouts.decode(" ".repeat(ControlLayouts.MAX_IMPORT_BYTES + 1), allowed)
        }
        val single = ControlLayout()
        assertThrows(IllegalArgumentException::class.java) { single.deletePage(single.selectedPage().id) }
    }

    private fun frame(
        balance: Long = 1000,
        contract: ContractPayload? = null,
        events: List<String>? = null,
        game: String = "IN_GAME"
    ) = TelemetryPayload(
        gameState = game,
        actor = ActorPayload(playerName = "Pilot", uecBalance = balance, contract = contract),
        events = events
    )

    @Test fun sessionsCountActualBalanceIncreasesTimeAndDeaths() {
        val t = SessionTracker()
        t.update(frame(), 0, 10000)
        t.update(frame(1500), 1000, 11000)
        t.update(frame(1200), 2000, 12000)
        t.update(frame(1200, events = listOf("ACTOR_DOWNED")), 3000, 13000)
        t.update(TelemetryPayload(events = listOf("ACTOR_DEAD")), 4000, 14000)
        t.update(frame(1200), 5000, 15000)
        t.update(frame(1200, game = "LOADING"), 6000, 16000)
        t.update(frame(1200), 7000, 17000)
        t.update(frame(1300), 20000, 30000)
        val s = t.data.current!!
        assertEquals(600L, s.auecEarned)
        assertEquals(300L, s.auecDecreases)
        assertEquals(1, s.deaths)
        assertEquals(4000L, s.playTimeMs)

        t.update(frame(game = "FRONT_END"), 21000, 31000)
        assertNull(t.data.current)
        assertEquals(s, t.data.history.single())
    }

    @Test fun contractsAreEstimatedOnlyWhenTrackedContractEndsNearIncome() {
        val c = ContractPayload(title = "Delivery", giver = "Giver")
        val t = SessionTracker()
        t.update(frame(contract = c), 0, 0)
        t.update(frame(contract = c.copy(completed = 1)), 100, 100)
        t.update(frame(), 200, 200)
        assertEquals(0, t.data.current!!.estimatedContracts)
        t.update(frame(balance = 2000), 300, 300)
        assertEquals(1, t.data.current!!.estimatedContracts)

        t.update(frame(balance = 2000, contract = c), 400, 400)
        t.update(frame(balance = 2500, contract = c), 500, 500)
        t.update(frame(balance = 2500), 600, 600)
        assertEquals(2, t.data.current!!.estimatedContracts)

        t.update(frame(balance = 2500, contract = c), 700, 700)
        t.update(frame(balance = 2500), 800, 800)
        t.update(frame(balance = 3000), 12000, 12000)
        assertEquals(2, t.data.current!!.estimatedContracts)
    }

    @Test fun statsIgnoreMissingStateDuplicateFramesAndRestoreHistory() {
        val t = SessionTracker()
        val f = frame(events = listOf("ACTOR_DEAD")).copy(seq = 5, gameTimeMs = 10)
        t.update(frame(), 0, 0)
        t.update(f, 100, 100)
        t.update(f, 200, 200)
        assertEquals(1, t.data.current!!.deaths)
        t.update(TelemetryPayload(actor = ActorPayload(uecBalance = 0, stateAvailable = false)), 300, 300)
        t.update(frame(), 400, 400)
        assertEquals(0L, t.data.current!!.auecEarned)
        assertEquals(0L, t.data.current!!.auecDecreases)

        val encoded = appJson.encodeToString(SessionHistory.serializer(), t.data)
        val restored = SessionTracker(appJson.decodeFromString(SessionHistory.serializer(), encoded))
        assertNull(restored.data.current)
        assertEquals(1, restored.data.history.size)
        restored.clearHistory()
        assertTrue(restored.data.history.isEmpty())
    }

    @Test fun zoneAlertsTriggerOnlyOnChanges() {
        val z = ZoneAlertTracker()
        fun f(crime: Int, arm: Boolean) = TelemetryPayload(actor = ActorPayload(crimeStat = crime, armisticeZone = arm))
        assertTrue(z.update(f(0, false)).isEmpty())
        assertTrue(z.update(f(0, false)).isEmpty())
        assertEquals(listOf(ZoneAlert.CRIME_INCREASED, ZoneAlert.ARMISTICE_ENTERED), z.update(f(1, true)).map { it.type })
        assertEquals(listOf(ZoneAlert.CRIME_DECREASED, ZoneAlert.ARMISTICE_LEFT), z.update(f(0, false)).map { it.type })
        assertTrue(z.update(TelemetryPayload(gameState = "LOADING")).isEmpty())
        assertTrue(z.update(f(2, true)).isEmpty())
        assertTrue(z.update(null).isEmpty())
        assertTrue(z.update(f(0, false)).isEmpty())
    }

    @Test fun miningCalculatesYieldAndLeavesUnknownValuesUnknown() {
        val r = MiningCalculator.calculate(MiningInput(rawScu = 32.0, yieldPct = 45.0, stationBonusPct = 5.0, refinedPrice = 1000.0))!!
        assertEquals(15.12, r.refinedScu, 0.00001)
        assertEquals(15120.0, r.grossValue!!, 0.00001)
        assertNull(r.refiningCost)
        assertNull(r.netValue)
        assertNull(r.minutes)

        val custom = MiningCalculator.calculate(MiningInput(
            rawScu = 10.0, yieldPct = 31.5, stationBonusPct = -8.0,
            refinedPrice = 100.0, rawPrice = 20.0, minutesPerScu = 2.0, costPerScu = 3.0))!!
        assertEquals(2.898, custom.refinedScu, 0.00001)
        assertEquals(30.0, custom.refiningCost!!, 0.00001)
        assertEquals(259.8, custom.netValue!!, 0.00001)
        assertEquals(200.0, custom.rawValue!!, 0.00001)
        assertEquals(20.0, custom.minutes!!, 0.00001)
        assertNull(MiningCalculator.calculate(MiningInput(-1.0, 45.0)))
        assertNull(MiningCalculator.calculate(MiningInput(1.0, 101.0)))
        assertEquals(1.5, MiningCalculator.parse("1,5")!!, 0.0)

        val ore = MiningOre("Test", qualities = listOf(MiningQuality("S", 971), MiningQuality("Perfect", 1000)))
        assertEquals("S", MiningCalculator.qualityTier(ore, 971))
        assertNull(MiningCalculator.qualityTier(ore, 970))
    }

    @Test fun bundledMiningDataIsCompleteAndConsistent() {
        val file = listOf(java.io.File("src/main/assets/mining.json"), java.io.File("app/src/main/assets/mining.json"))
            .first { it.exists() }
        val data = appJson.decodeFromString(MiningData.serializer(), file.readText())
        assertTrue(data.label.startsWith("Alpha 5.0, data as of 2027-01-02, source: "))
        val levski = data.stations.first { it.name == "Levski" }
        assertEquals("Nyx", levski.system)
        assertEquals(8.0, levski.bonuses["Corundum"]!!.percent, 0.001)
        assertEquals(1.0, levski.bonuses["Savrilium"]!!.percent, 0.001)
        assertEquals(9, data.methods.size)
        assertEquals(20, data.stations.size)
        val names = data.ores.map { it.name }.toSet()
        assertTrue(data.stations.all { s -> s.bonuses.keys.all { it in names } })
        assertTrue(data.sources.all { it.url.startsWith("https://") })
    }

    @Test fun reconnectBackoffCapsAndCertificateFailuresAreRecognized() {
        assertEquals(listOf(1L, 2L, 4L, 8L, 16L, 30L, 30L), (0..6).map { ReconnectPolicy.delaySeconds(it) })
        assertTrue(ReconnectPolicy.isPinFailure(RuntimeException(CertificateException("pin"))))
        assertFalse(ReconnectPolicy.isPinFailure(java.io.IOException("offline")))
    }

    @Test fun largeValidLayoutsSurviveRestartAndExportImport() {
        val pages = (0 until ControlLayouts.MAX_PAGES).map { pi ->
            ControlPage(
                id = "page-$pi-" + "p".repeat(80),
                name = "Page $pi",
                buttons = (0 until ControlLayouts.MAX_BUTTONS).map { bi ->
                    ControlButton(id = "button-$pi-$bi-" + "b".repeat(80),
                        action = "v_toggle_landing_system", label = "L".repeat(40), icon = "warning")
                }
            )
        }
        val layout = ControlLayouts.validate(ControlLayout(pages = pages, selectedPageId = pages.first().id), allowed)
        val saved = appJson.encodeToString(ControlLayout.serializer(), layout)
        assertTrue(saved.toByteArray(Charsets.UTF_8).size > ControlLayouts.MAX_IMPORT_BYTES)
        assertEquals(layout, ControlLayouts.decodeSaved(saved, allowed))

        val exported = ControlLayouts.encode(layout)
        assertTrue(exported.toByteArray(Charsets.UTF_8).size <= ControlLayouts.MAX_IMPORT_BYTES)
        assertEquals(layout, ControlLayouts.decode(exported, allowed))
        assertThrows(IllegalArgumentException::class.java) { ControlLayouts.decode(saved, allowed) }
        assertThrows(IllegalArgumentException::class.java) {
            ControlLayouts.decodeSaved(saved.replace("v_toggle_landing_system", "not_allowed"), allowed)
        }
    }

    @Test fun bundledMiningStationIdsAreUniqueAndKeep124Ids() {
        val file = listOf(java.io.File("src/main/assets/mining.json"), java.io.File("app/src/main/assets/mining.json"))
            .first { it.exists() }
        val data = appJson.decodeFromString(MiningData.serializer(), file.readText())
        val ids = data.stations.map { it.id }
        assertEquals("station ids must be unique", ids.size, ids.toSet().size)
        assertTrue(ids.none { it.isBlank() })

        // Station ids shipped in 1.2.4 (UEX terminal ids). Saved station selection and per-station
        // bonus overrides are keyed by these ids and must survive an upgrade.
        val ids124 = mapOf(
            "Levski" to "788",
            "Pyro Gateway (Nyx)" to "775",
            "Stanton Gateway (Nyx)" to "817",
            "Checkmate Station" to "431",
            "Nyx Gateway (Pyro)" to "755",
            "Orbituary" to "432",
            "Ruin Station" to "580",
            "Stanton Gateway (Pyro)" to "581",
            "ARC-L1 Wide Forest Station" to "246",
            "ARC-L2 Lively Pathway Station" to "247",
            "ARC-L4 Faint Glen Station" to "250",
            "CRU-L1 Ambitious Dream Station" to "245",
            "HUR-L1 Green Glade Station" to "248",
            "HUR-L2 Faithful Dream Station" to "249",
            "MIC-L1 Shallow Frontier Station" to "242",
            "MIC-L2 Long Forest Station" to "243",
            "MIC-L5 Modern Icarus Station" to "244",
            "Nyx Gateway (Stanton)" to "255",
            "Pyro Gateway (Stanton)" to "254",
            "Terra Gateway (Stanton)" to "256"
        )
        for ((name, id) in ids124) {
            assertEquals("id for " + name, id, data.stations.first { it.name == name }.id)
        }
        assertTrue(ids.containsAll(ids124.values))
        // Selecting ARC-L2 by id must not resolve to Levski.
        assertEquals("ARC-L2 Lively Pathway Station", data.stations.first { it.id == "247" }.name)
        assertEquals("Levski", data.stations.first { it.id == "788" }.name)
    }
}
