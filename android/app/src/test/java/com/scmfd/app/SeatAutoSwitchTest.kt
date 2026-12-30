package com.scmfd.app

import com.scmfd.app.data.SeatAutoSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeatAutoSwitchTest {
    private fun SeatAutoSwitch.frame(
        loco: String?,
        vehicle: Boolean = false,
        seat: String = "",
        events: List<String>? = null,
        auto: Boolean = true,
        state: Boolean = true,
        actor: Boolean = true
    ) = onFrame(auto, actor, state, loco, vehicle, seat, events)

    @Test
    fun seatedWithoutVehicleThenVehicleStillSwitchesToShip() {
        val s = SeatAutoSwitch()
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ON_FOOT"))
        // Locomotion becomes seated one frame before the vehicle frame exists.
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = false))
        assertNull(s.frame("SEATED", vehicle = true))
    }

    @Test
    fun seatedWithVehicleSwitchesAndExitReturnsOnFoot() {
        val s = SeatAutoSwitch()
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ON_FOOT"))
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = true, seat = "Pilot Seat"))
        assertNull(s.frame("SEATED", vehicle = true))
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ON_FOOT"))
        assertNull(s.frame("EVA"))
    }

    @Test
    fun enterEventNameVariantsSwitchEvenIfLocomotionLags() {
        for (name in listOf("ACTOR_ENTER_SEAT", "ACTORENTERSEAT", "ENTER_SEAT", "ENTERED_SEAT", "GameEventTypeActorEnterSeat")) {
            val s = SeatAutoSwitch()
            s.frame("ON_FOOT")
            assertEquals(name, SeatAutoSwitch.Target.SHIP, s.frame("ON_FOOT", events = listOf(name)))
            // State has not caught up yet; stay on ship.
            assertNull(name, s.frame("ON_FOOT"))
            assertNull(name, s.frame("SEATED", vehicle = true))
        }
    }

    @Test
    fun leaveEventNameVariantsReturnOnFoot() {
        for (name in listOf("ACTOR_LEAVE_SEAT", "ACTORLEAVESEAT", "LEAVE_SEAT", "LEFT_SEAT", "EXIT_SEAT")) {
            val s = SeatAutoSwitch()
            s.frame("ON_FOOT")
            s.frame("SEATED", vehicle = true)
            assertEquals(name, SeatAutoSwitch.Target.ON_FOOT, s.frame("SEATED", vehicle = true, events = listOf(name)))
        }
    }

    @Test
    fun manualChoiceHoldsUntilNextRealTransition() {
        val s = SeatAutoSwitch()
        s.frame("ON_FOOT")
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = true))
        // User manually opens On Foot while still seated: later seated frames must not switch back.
        assertNull(s.frame("SEATED", vehicle = true))
        assertNull(s.frame("SEATED", vehicle = true))
        // Leaving is the next real transition.
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ON_FOOT"))
        // User manually opens Ship while on foot: stay until next enter.
        assertNull(s.frame("ON_FOOT"))
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = false))
    }

    @Test
    fun missedEventStillSwitchesFromState() {
        val s = SeatAutoSwitch()
        s.frame("ON_FOOT")
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = true, events = emptyList()))
    }

    @Test
    fun reconnectWhileAlreadySeatedSwitchesToShip() {
        val s = SeatAutoSwitch()
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("SEATED", vehicle = true))
    }

    @Test
    fun compactLocomotionNamesAreRecognized() {
        val s = SeatAutoSwitch()
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ONFOOT"))
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("Seated", vehicle = false))
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ONFOOT"))
    }

    @Test
    fun disabledAutoSwitchDoesNotChangeTabButTracksState() {
        val s = SeatAutoSwitch()
        assertNull(s.frame("ON_FOOT", auto = false))
        assertNull(s.frame("SEATED", vehicle = true, auto = false))
        // Enabling later does not replay the missed edge.
        assertNull(s.frame("SEATED", vehicle = true, auto = true))
        assertEquals(SeatAutoSwitch.Target.ON_FOOT, s.frame("ON_FOOT"))
    }

    @Test
    fun vehiclePresenceCountsAsSeatedWhenNotOnFoot() {
        val s = SeatAutoSwitch()
        s.frame("ON_FOOT")
        assertEquals(SeatAutoSwitch.Target.SHIP, s.frame("UNSPECIFIED", vehicle = true, state = true))
    }
}
