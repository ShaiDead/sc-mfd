package com.scmfd.app

import com.scmfd.app.data.*
import org.junit.Assert.*
import org.junit.Test

class PortLockTest {
    private val ports = listOf("v_toggle_all_portlocks", "v_lock_all_ports", "v_unlock_all_ports")
    private val doors = listOf("v_toggle_all_doorlocks", "v_lock_all_doors", "v_unlock_all_doors")

    @Test
    fun portLockQuickControlSendsOfficialToggleTap() {
        val action = ShipControlResolver.resolvePortLockAction()
        assertEquals("v_toggle_all_portlocks", action)
        assertEquals(action, ShipOverviewActions.LOCKS)
        assertTrue(ShipOverviewActions.allowed(DefaultActionCatalog.all, action))
        assertFalse(ShipOverviewActions.allowed(emptyList(), action))

        val toml = listOf(java.io.File("../../proto/actions.toml"), java.io.File("../proto/actions.toml"), java.io.File("proto/actions.toml"))
            .firstOrNull { it.exists() }
        val blocks = toml?.readText()?.split("[[action]]")
        for (name in ports + doors) {
            val item = DefaultActionCatalog.all.firstOrNull { it.name == name }
            assertNotNull(name, item)
            assertEquals("seat_general", item!!.category)
            assertFalse(item.holdable)
            if (blocks != null) {
                val block = blocks.firstOrNull { it.contains("name     = \"" + name + "\"") || Regex("name\\s*=\\s*\"" + name + "\"").containsMatchIn(it) }
                assertNotNull(name + " missing from actions.toml", block)
                assertFalse(name + " should be a tap action", block!!.contains("holdable = true"))
            }
        }
    }

    @Test
    fun portIndicatorIsIndependentOfDoorLockState() {
        val t = ShipIndicatorTracker()
        val lockedDoors = VehiclePayload(name = "Zeus Mk II CL", doorsLocked = "LOCKED")
        val unlockedDoors = lockedDoors.copy(doorsLocked = "UNLOCKED")

        assertFalse(t.onTelemetry(lockedDoors).portsLocked)
        val first = t.onActionSent("v_toggle_all_portlocks")
        assertTrue(first.portsLocked)
        assertTrue(first.doorsLocked)
        t.onActionSucceeded("v_toggle_all_portlocks")

        assertTrue(t.onTelemetry(unlockedDoors).portsLocked)
        assertTrue(t.onTelemetry(lockedDoors.copy(doorsLocked = "UNSPECIFIED")).portsLocked)
        for (name in doors) assertTrue(t.onActionSent(name).portsLocked)

        assertFalse(t.onActionSent("v_unlock_all_ports").portsLocked)
        assertTrue(t.onActionSent("v_lock_all_ports").portsLocked)
        assertFalse(t.onActionSent("v_toggle_all_portlocks").portsLocked)
    }

    @Test
    fun portActionsDoNotChangeDoorLocks_andFailuresRollBack() {
        val t = ShipIndicatorTracker()
        val v = VehiclePayload(name = "Zeus Mk II CL", doorsLocked = "UNSPECIFIED")
        val initial = t.onTelemetry(v)

        for (name in ports) {
            val before = t.onTelemetry(v)
            val after = t.onActionSent(name)
            assertEquals(initial.doorsLocked, after.doorsLocked)
            assertEquals(before.portsLocked, t.onActionFailed(name).portsLocked)
        }

        assertTrue(t.onActionSent("v_toggle_all_portlocks").portsLocked)
        t.onActionSucceeded("v_toggle_all_portlocks")
        // A late failure after success must not undo the accepted action.
        assertTrue(t.onActionFailed("v_toggle_all_portlocks").portsLocked)

        for (name in listOf("v_unlock_all_ports", "v_toggle_all_portlocks")) {
            assertFalse(t.onActionSent(name).portsLocked)
            assertTrue(t.onActionFailed(name).portsLocked)
        }
    }

    @Test
    fun portIndicatorResetsOnExitAndShipChange() {
        val t = ShipIndicatorTracker()
        val v = VehiclePayload(name = "Zeus Mk II CL")
        t.onTelemetry(v)
        t.onActionSent("v_toggle_all_portlocks")
        assertFalse(t.onTelemetry(v.copy(name = "Cutlass Black")).portsLocked)

        t.onActionSent("v_toggle_all_portlocks")
        assertFalse(t.onTelemetry(null).portsLocked)
        assertFalse(t.onTelemetry(v).portsLocked)

        t.onActionSent("v_toggle_all_portlocks")
        t.reset()
        assertFalse(t.onTelemetry(v).portsLocked)
    }

    @Test
    fun vtolAndPortLocksHideEstimateBadges_butKeepTracking() {
        val t = ShipIndicatorTracker()
        val v = VehiclePayload(name = "Zeus Mk II CL", vtol = "UNSPECIFIED", gear = "UNSPECIFIED",
            doorsOpen = "UNSPECIFIED", doorsLocked = "UNSPECIFIED")
        t.onTelemetry(v)
        val pressed = t.onActionSent("v_vtol_toggle")
        assertTrue(pressed.vtol)
        assertTrue(pressed.vtolEstimated)
        assertNull(pressed.quickControlBadge("VTOL"))

        val port = t.onActionSent("v_toggle_all_portlocks")
        assertTrue(port.portsLocked)
        assertNull(port.quickControlBadge("Port Locks"))
        assertEquals("EST", port.quickControlBadge("Gear"))
        assertEquals("EST", port.quickControlBadge("Doors"))

        val rolled = t.onActionFailed("v_vtol_toggle")
        assertFalse(rolled.vtol)
        assertNull(rolled.quickControlBadge("VTOL"))

        val live = t.onTelemetry(v.copy(vtol = "DEPLOYED", gear = "DEPLOYED", doorsOpen = "OPENED"))
        for (control in listOf("VTOL", "Port Locks", "Gear", "Doors")) assertNull(live.quickControlBadge(control))
    }

    @Test
    fun doorLockActionsRemainAvailableInCustomControls() {
        val names = DefaultActionCatalog.all.map { it.name }.toSet()
        val page = ControlPage(name = "Locks", buttons = (doors + ports).map { ControlButton(action = it) })
        val layout = ControlLayout(pages = listOf(page), selectedPageId = page.id)
        val decoded = ControlLayouts.decode(ControlLayouts.encode(layout), names)
        assertEquals(doors + ports, decoded.pages.first().buttons.map { it.action })

        val defaults = ControlLayouts.defaults().pages.flatMap { it.buttons }.map { it.action }
        assertFalse(defaults.any { it in doors })
        assertTrue("emote_dance" in names)
    }
}
