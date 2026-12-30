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
}
