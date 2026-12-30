package com.scmfd.app.data

/**
 * Decides when the phone should auto-switch between On Foot and Ship.
 *
 * Edge-triggered on the seated / on-foot state, and also on seat enter/leave
 * events when those arrive (including compact live names such as ACTORENTERSEAT).
 * A manual tab choice is not overridden until the next real transition.
 */
class SeatAutoSwitch {
    enum class Target { SHIP, ON_FOOT }

    private enum class Presence { UNKNOWN, FOOT, SEATED }

    private var presence = Presence.UNKNOWN
    /** Enter event arrived before the state stream reported SEATED. */
    private var awaitSeatedState = false

    fun reset() {
        presence = Presence.UNKNOWN
        awaitSeatedState = false
    }

    fun onFrame(
        autoSwitch: Boolean,
        actorPresent: Boolean,
        stateAvailable: Boolean,
        locomotion: String?,
        vehiclePresent: Boolean,
        seatName: String?,
        events: List<String>?
    ): Target? {
        if (!actorPresent) return null

        val loco = normalize(locomotion)
        val foot = stateAvailable && (loco == "ONFOOT" || loco == "EVA")
        val seatedLoco = stateAvailable && loco == "SEATED"
        val seatedByVehicle = vehiclePresent && !foot
        val seatedBySeat = !seatName.isNullOrBlank() && !foot && stateAvailable
        val seatedEvidence = seatedLoco || seatedByVehicle || seatedBySeat

        var sawEnter = false
        var sawLeave = false
        events.orEmpty().forEach { ev ->
            when {
                isEnterEvent(ev) -> { sawEnter = true; sawLeave = false }
                isLeaveEvent(ev) -> { sawLeave = true; sawEnter = false }
            }
        }

        var target: Target? = null

        if (sawLeave) {
            awaitSeatedState = false
            if (presence == Presence.SEATED) target = Target.ON_FOOT
            presence = Presence.FOOT
        }

        if (sawEnter) {
            val wasSeated = presence == Presence.SEATED
            presence = Presence.SEATED
            if (!seatedLoco) awaitSeatedState = true else awaitSeatedState = false
            if (!wasSeated) target = Target.SHIP
        } else if (!sawLeave) {
            if (seatedEvidence) {
                awaitSeatedState = false
                if (presence != Presence.SEATED) {
                    presence = Presence.SEATED
                    target = Target.SHIP
                }
            } else if (foot) {
                if (!awaitSeatedState && presence != Presence.FOOT) {
                    val was = presence
                    presence = Presence.FOOT
                    if (was == Presence.SEATED || was == Presence.UNKNOWN) target = Target.ON_FOOT
                }
            }
        } else if (foot && presence != Presence.FOOT) {
            presence = Presence.FOOT
        }

        if (!autoSwitch) return null
        return target
    }

    companion object {
        fun normalize(raw: String?): String =
            raw.orEmpty().uppercase().filter { it.isLetterOrDigit() }

        fun isEnterEvent(raw: String): Boolean {
            val n = normalize(raw)
            return n == "ACTORENTERSEAT" || n == "ENTERSEAT" || n == "ENTEREDSEAT" ||
                n == "GAMEEVENTTYPEACTORENTERSEAT" || n.endsWith("ENTERSEAT") || n.endsWith("ENTEREDSEAT")
        }

        fun isLeaveEvent(raw: String): Boolean {
            val n = normalize(raw)
            return n == "ACTORLEAVESEAT" || n == "LEAVESEAT" || n == "LEFTSEAT" ||
                n == "EXITSEAT" || n == "EXITEDSEAT" || n == "GAMEEVENTTYPEACTORLEAVESEAT" ||
                n.endsWith("LEAVESEAT") || n.endsWith("LEFTSEAT")
        }
    }
}
