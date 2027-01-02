package com.scmfd.app

import com.scmfd.app.data.*
import org.junit.Assert.*
import org.junit.Test

class FlightCueTest {
    private fun frame(
        qt: String = "IDLE",
        eta: Float? = null,
        gear: String = "RETRACTED",
        radar: Float = 800f,
        landed: Boolean = false,
        dest: String? = "Port Tressler"
    ) = TelemetryPayload(
        gameState = "IN_GAME",
        actor = ActorPayload(playerName = "Pilot"),
        vehicle = VehiclePayload(
            qtState = qt,
            qtEtaSeconds = eta,
            qtDestination = dest,
            gear = gear,
            radarAltitude = radar,
            isLanded = landed
        )
    )

    @Test
    fun quantumArrivalAndCountdown() {
        val t = FlightCueTracker()
        t.update(frame("TRAVELING", 42f), 0, 150f, 12, true, true)
        val cd = t.countdown(2000)
        assertTrue(cd.traveling)
        assertEquals("Port Tressler", cd.destination)
        assertEquals(40f, cd.remainingSeconds!!, 0.05f)

        t.update(frame("TRAVELING", 2f), 3000, 150f, 12, true, true)
        assertEquals(listOf(FlightCue.QUANTUM_ARRIVAL), t.update(frame("COOLDOWN"), 4000, 150f, 12, true, true))

        val abort = FlightCueTracker()
        abort.update(frame("TRAVELING", 40f), 0, 150f, 12, true, true)
        assertTrue(abort.update(frame("IDLE"), 1000, 150f, 12, true, true).isEmpty())
    }

    @Test
    fun landingWarnsWithHysteresisAndCooldown() {
        val t = FlightCueTracker()
        assertTrue(t.update(frame(radar = 400f), 0, 150f, 12, true, true).isEmpty())
        assertEquals(listOf(FlightCue.LANDING_GEAR_UP), t.update(frame(radar = 120f), 1000, 150f, 12, true, true))
        assertTrue(t.update(frame(radar = 100f), 2000, 150f, 12, true, true).isEmpty())
        assertTrue(t.update(frame(radar = 170f), 3000, 150f, 12, true, true).isEmpty())
        assertTrue(t.update(frame(radar = 130f), 4000, 150f, 12, true, true).isEmpty())
        assertTrue(t.update(frame(radar = 220f), 5000, 150f, 12, true, true).isEmpty())
        assertEquals(listOf(FlightCue.LANDING_GEAR_UP), t.update(frame(radar = 100f), 20000, 150f, 12, true, true))
        assertTrue(FlightCueTracker().update(frame(gear = "DEPLOYED", radar = 50f), 0, 150f, 12, true, true).isEmpty())
    }

    @Test
    fun overviewActionsAreAllowListedNames() {
        val names = DefaultActionCatalog.all.map { it.name }.toSet()
        assertTrue(ShipOverviewActions.DOORS in names)
        assertTrue(ShipOverviewActions.LOCKS in names)
        assertTrue(ShipOverviewActions.LIGHTS in names)
        assertTrue(ShipOverviewActions.GEAR in names)
        assertFalse(ShipOverviewActions.allowed(emptyList(), ShipOverviewActions.DOORS))
    }

    @Test
    fun earlyEndedTravelAndPowerLossDoNotAnnounceArrival() {
        val t = FlightCueTracker()
        t.update(frame("TRAVELING", 3f), 0, 150f, 12, true, true)
        assertTrue(t.update(frame("TRAVELING", null), 100, 150f, 12, true, true).isEmpty())
        assertNull(t.countdown(100).remainingSeconds)
        assertTrue(t.update(frame("COOLDOWN", dest = null), 200, 150f, 12, true, true).isEmpty())

        t.update(frame("TRAVELING", 3f), 1000, 150f, 12, true, true)
        assertTrue(t.update(frame("OFF", dest = null), 1100, 150f, 12, true, true).isEmpty())

        t.update(frame("TRAVELING", 2f), 2000, 150f, 12, true, true)
        assertEquals(listOf(FlightCue.QUANTUM_ARRIVAL), t.update(frame("COOLDOWN", dest = null), 4000, 150f, 12, true, true))
    }

    @Test
    fun newTripDoesNotShowPreviousHiddenDestination() {
        val t = FlightCueTracker()
        t.update(frame("ALIGNING", dest = "Port Tressler"), 0, 150f, 12, true, true)
        t.update(frame("IDLE", dest = null), 100, 150f, 12, true, true)
        t.update(frame("ALIGNING", dest = null), 200, 150f, 12, true, true)
        assertNull(t.countdown(200).destination)
    }

    @Test
    fun landingWarningWaitsForCooldownIfDangerRemains() {
        val t = FlightCueTracker()
        assertEquals(listOf(FlightCue.LANDING_GEAR_UP), t.update(frame(radar = 100f), 0, 150f, 12, true, true))
        t.update(frame(gear = "DEPLOYED", radar = 100f), 1000, 150f, 12, true, true)
        assertTrue(t.update(frame(radar = 100f), 2000, 150f, 12, true, true).isEmpty())
        assertEquals(listOf(FlightCue.LANDING_GEAR_UP), t.update(frame(radar = 100f), 12000, 150f, 12, true, true))
        assertTrue(t.update(frame(radar = 100f), 30000, 150f, 12, true, true).isEmpty())
    }

    @Test
    fun shipIndicatorTracker_usesTelemetryWhenKnown_andTracksPressesWhenUnspecified() {
        val tracker = ShipIndicatorTracker()

        // Telemetry reports DEPLOYING VTOL and DEPLOYED Gear -> live state, not estimated
        val live = tracker.onTelemetry(VehiclePayload(name = "Cutlass Black", vtol = "DEPLOYING", gear = "DEPLOYED", doorsOpen = "CLOSED", doorsLocked = "LOCKED"))
        assertTrue(live.vtol)
        assertFalse(live.vtolEstimated)
        assertTrue(live.gear)
        assertFalse(live.gearEstimated)

        // Telemetry omits VTOL (UNSPECIFIED) -> estimated fallback tracks user presses
        val unspec = tracker.onTelemetry(VehiclePayload(name = "Zeus Mk II CL", vtol = "UNSPECIFIED", gear = "RETRACTED"))
        assertFalse(unspec.vtol)
        assertTrue(unspec.vtolEstimated)

        val afterPress = tracker.onActionSent("v_vtol_toggle")
        assertTrue(afterPress.vtol)
        assertTrue(afterPress.vtolEstimated)

        // Failed toggle rolls back local estimate
        val afterFail = tracker.onActionFailed("v_vtol_toggle")
        assertFalse(afterFail.vtol)

        // Leaving ship resets local estimate
        tracker.onActionSent("v_vtol_on")
        val onFoot = tracker.onTelemetry(null)
        assertFalse(onFoot.vtol)
    }

    @Test
    fun all34EmotesAndPingMatchOfficialCatalog() {
        val emotes = DefaultActionCatalog.all.filter { it.category == "player_emotes" }
        assertEquals(34, emotes.size)
        assertTrue(emotes.any { it.name == "emote_dance" })
        for (e in emotes) {
            assertFalse("Emote ${e.name} should not be holdable", e.holdable)
            assertTrue("Emote ${e.name} should have display label", EmoteGroups.displayLabel(e.name).isNotBlank())
            assertTrue("Emote ${e.name} should have group", EmoteGroups.groupOf(e.name).isNotBlank())
        }

        val ping = DefaultActionCatalog.all.firstOrNull { it.name == "v_invoke_ping" }
        assertNotNull(ping)
        assertTrue(ping!!.holdable)
        assertEquals("spaceship_radar", ping.category)
    }

    @Test
    fun bestRefineriesForOre_ranksAndFiltersBySystem_andHandlesMissing() {
        val stations = listOf(
            RefineryStation("1", "Levski", "Nyx", mapOf("Corundum" to RefineryBonus(8.0, "2026-12-19"), "Savrilium" to RefineryBonus(1.0, "2026-12-19"))),
            RefineryStation("2", "MIC-L5 Modern Icarus Station", "Stanton", mapOf("Savrilium" to RefineryBonus(6.0, "2026-10-20"))),
            RefineryStation("3", "Ruin Station", "Pyro", mapOf("Corundum" to RefineryBonus(-5.0, "2026-12-01")))
        )
        val corundumAll = MiningCalculator.bestRefineriesForOre(stations, "Corundum", "All")
        assertEquals(2, corundumAll.size)
        assertEquals("Levski", corundumAll[0].station.name)
        assertEquals(8.0, corundumAll[0].bonusPct, 0.001)

        val savNyx = MiningCalculator.bestRefineriesForOre(stations, "Savrilium", "Nyx")
        assertEquals(1, savNyx.size)
        assertEquals("Levski", savNyx[0].station.name)
        assertEquals(1.0, savNyx[0].bonusPct, 0.001)

        val missing = MiningCalculator.bestRefineriesForOre(stations, "Stileron", "All")
        assertTrue(missing.isEmpty())
    }

    @Test
    fun shipIndicatorTracker_rollsBackExplicitActionsToPreviousEstimate() {
        val unknown = VehiclePayload(name = "Zeus Mk II CL", vtol = "UNSPECIFIED", gear = "UNSPECIFIED", doorsOpen = "UNSPECIFIED", doorsLocked = "UNSPECIFIED")

        // Explicit VTOL on, then rejected -> back to off
        val t1 = ShipIndicatorTracker()
        t1.onTelemetry(unknown)
        assertTrue(t1.onActionSent("v_vtol_on").vtol)
        assertFalse(t1.onActionFailed("v_vtol_on").vtol)
        // Explicit VTOL off after VTOL on -> rejected -> stays on
        t1.onActionSent("v_vtol_on")
        t1.onActionSucceeded("v_vtol_on")
        assertFalse(t1.onActionSent("v_vtol_off").vtol)
        assertTrue(t1.onActionFailed("v_vtol_off").vtol)

        // Gear deploy / retract
        val t2 = ShipIndicatorTracker()
        t2.onTelemetry(unknown)
        assertTrue(t2.onActionSent("v_deploy_landing_system").gear)
        assertFalse(t2.onActionFailed("v_deploy_landing_system").gear)
        t2.onActionSent("v_deploy_landing_system")
        t2.onActionSucceeded("v_deploy_landing_system")
        assertFalse(t2.onActionSent("v_retract_landing_system").gear)
        assertTrue(t2.onActionFailed("v_retract_landing_system").gear)

        // Doors open / close
        val t3 = ShipIndicatorTracker()
        t3.onTelemetry(unknown)
        assertTrue(t3.onActionSent("v_open_all_doors").doorsOpen)
        assertFalse(t3.onActionFailed("v_open_all_doors").doorsOpen)
        t3.onActionSent("v_open_all_doors")
        assertFalse(t3.onActionSent("v_close_all_doors").doorsOpen)
        assertTrue(t3.onActionFailed("v_close_all_doors").doorsOpen)

        // Locks: default estimate locked; unlock rejected -> locked again; lock rejected -> unlocked
        val t4 = ShipIndicatorTracker()
        t4.onTelemetry(unknown)
        assertFalse(t4.onActionSent("v_unlock_all_doors").doorsLocked)
        assertTrue(t4.onActionFailed("v_unlock_all_doors").doorsLocked)
        t4.onActionSent("v_unlock_all_doors")
        t4.onActionSucceeded("v_unlock_all_doors")
        assertTrue(t4.onActionSent("v_lock_all_doors").doorsLocked)
        assertFalse(t4.onActionFailed("v_lock_all_doors").doorsLocked)

        // A failure for an action that was never sent changes nothing
        assertFalse(t4.onActionFailed("v_vtol_toggle").vtol)
    }

    @Test
    fun shipIndicatorTracker_estimateActionsAreOfficialIds_andConcurrentCallsAreSafe() {
        val toml = listOf(java.io.File("../../proto/actions.toml"), java.io.File("../proto/actions.toml"), java.io.File("proto/actions.toml"))
            .firstOrNull { it.exists() }
        if (toml != null) {
            val names = Regex("name\\s*=\\s*\"([^\"]+)\"").findAll(toml.readText()).map { it.groupValues[1] }.toSet()
            for (a in ShipIndicatorTracker.ESTIMATE_ACTIONS) assertTrue(a + " missing from actions.toml", a in names)
        }
        val tracker = ShipIndicatorTracker()
        val unknown = VehiclePayload(name = "Cutlass Black", vtol = "UNSPECIFIED")
        val threads = (0 until 4).map { i ->
            Thread {
                repeat(500) {
                    if (i % 2 == 0) tracker.onTelemetry(unknown) else tracker.onActionSent("v_vtol_toggle")
                    tracker.onActionFailed("v_vtol_toggle")
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(tracker.onTelemetry(unknown).vtolEstimated)
    }
}
