package com.scmfd.app.data

enum class FlightCue { QUANTUM_ARRIVAL, LANDING_GEAR_UP }

data class QuantumCountdown(
    val active: Boolean = false,
    val traveling: Boolean = false,
    val destination: String? = null,
    val remainingSeconds: Float? = null,
    val state: String = "IDLE"
)

/**
 * Detects quantum arrival and low-altitude flight with landing gear up.
 * First valid observation only establishes a baseline. Caller supplies monotonic milliseconds.
 */
class FlightCueTracker {
    private var qtState: String? = null
    private var lastTravelEta: Float? = null
    private var sawTravel = false
    private var landingLatched = false
    private var landingPending = false
    private var qtEndedEarly = false
    private var lastLandingMs: Long? = null
    private var lastArrivalMs: Long? = null
    private var etaAnchorSeconds: Float? = null
    private var etaAnchorMs: Long = 0
    private var destination: String? = null

    fun reset() {
        qtState = null
        lastTravelEta = null
        sawTravel = false
        landingLatched = false
        landingPending = false
        qtEndedEarly = false
        etaAnchorSeconds = null
        destination = null
    }

    fun countdown(nowMs: Long): QuantumCountdown {
        val state = qtState ?: return QuantumCountdown()
        val active = state == "TRAVELING" || state == "ALIGNING"
        val remaining = etaAnchorSeconds?.let { base ->
            (base - (nowMs - etaAnchorMs) / 1000f).coerceAtLeast(0f)
        }
        return QuantumCountdown(
            active = active,
            traveling = state == "TRAVELING",
            destination = destination,
            remainingSeconds = if (state == "TRAVELING") remaining else null,
            state = state
        )
    }

    fun update(
        telemetry: TelemetryPayload?,
        nowMs: Long,
        landingAltitudeM: Float,
        landingCooldownSeconds: Int,
        quantumEnabled: Boolean,
        landingEnabled: Boolean
    ): List<FlightCue> {
        if (telemetry == null || telemetry.gameState != "IN_GAME") {
            reset()
            return emptyList()
        }
        val vehicle = telemetry.vehicle
        if (vehicle == null) {
            qtState = null
            lastTravelEta = null
            sawTravel = false
            landingLatched = false
            landingPending = false
            qtEndedEarly = false
            etaAnchorSeconds = null
            destination = null
            return emptyList()
        }

        val cues = mutableListOf<FlightCue>()
        updateQuantum(vehicle, nowMs, quantumEnabled, cues)
        updateLanding(vehicle, nowMs, landingAltitudeM, landingCooldownSeconds, landingEnabled, cues)
        return cues
    }

    private fun updateQuantum(vehicle: VehiclePayload, nowMs: Long, enabled: Boolean, cues: MutableList<FlightCue>) {
        val state = vehicle.qtState
        val previouslyActive = qtState == "TRAVELING" || qtState == "ALIGNING"
        val active = state == "TRAVELING" || state == "ALIGNING"
        if (!previouslyActive && active) destination = null
        if (active || !previouslyActive) {
            if (!vehicle.qtDestination.isNullOrBlank()) destination = vehicle.qtDestination
        }
        if (state == "TRAVELING") {
            sawTravel = true
            val eta = vehicle.qtEtaSeconds
            if (eta != null && eta.isFinite() && eta >= 0f) {
                lastTravelEta = eta
                etaAnchorSeconds = eta
                etaAnchorMs = nowMs
                qtEndedEarly = false
            } else if (eta == null && lastTravelEta != null) {
                // The telemetry protocol clears ETA while traveling if the travel ends early.
                qtEndedEarly = true
                etaAnchorSeconds = null
            }
        } else if (sawTravel && qtState == "TRAVELING") {
            val arrived = !qtEndedEarly &&
                (state == "COOLDOWN" || (state == "IDLE" && lastTravelEta != null && lastTravelEta!! <= ARRIVAL_ETA_SECONDS))
            sawTravel = false
            lastTravelEta = null
            etaAnchorSeconds = null
            qtEndedEarly = false
            if (arrived && enabled && ready(lastArrivalMs, EVENT_COOLDOWN_MS, nowMs)) {
                cues += FlightCue.QUANTUM_ARRIVAL
                lastArrivalMs = nowMs
            }
            if (state != "ALIGNING") destination = vehicle.qtDestination
        } else if (state != "TRAVELING") {
            if (state != "ALIGNING") {
                sawTravel = false
                etaAnchorSeconds = null
                destination = vehicle.qtDestination
                qtEndedEarly = false
            }
        }
        qtState = state
    }

    private fun updateLanding(
        vehicle: VehiclePayload,
        nowMs: Long,
        thresholdM: Float,
        cooldownSeconds: Int,
        enabled: Boolean,
        cues: MutableList<FlightCue>
    ) {
        val altitude = altitudeOf(vehicle)
        if (altitude == null) {
            landingLatched = false
            landingPending = false
            return
        }
        val gearUp = vehicle.gear == "RETRACTED" || vehicle.gear == "RETRACTING"
        val danger = !vehicle.isLanded && gearUp && altitude < thresholdM
        val recovered = vehicle.isLanded || !gearUp || altitude >= thresholdM + LANDING_HYSTERESIS_M
        if (landingLatched && recovered) {
            landingLatched = false
            landingPending = false
        }
        if (danger && !landingLatched) {
            landingLatched = true
            landingPending = enabled
        }
        if (!enabled) landingPending = false
        if (landingPending && danger && ready(lastLandingMs, cooldownSeconds.coerceAtLeast(0) * 1000L, nowMs)) {
            landingPending = false
            cues += FlightCue.LANDING_GEAR_UP
            lastLandingMs = nowMs
        }
    }

    companion object {
        const val ARRIVAL_ETA_SECONDS = 8f
        const val LANDING_HYSTERESIS_M = 40f
        const val EVENT_COOLDOWN_MS = 4000L

        fun altitudeOf(vehicle: VehiclePayload): Float? {
            if (vehicle.radarAltitude.isFinite() && vehicle.radarAltitude > 0f) return vehicle.radarAltitude
            val sea = vehicle.altitude
            if (sea != null && sea.isFinite() && sea >= 0f) return sea
            return null
        }

        private fun ready(last: Long?, cooldownMs: Long, nowMs: Long): Boolean =
            last == null || nowMs - last >= cooldownMs
    }
}

object ShipOverviewActions {
    const val DOORS = "v_toggle_all_doors"
    const val LOCKS = "v_toggle_all_portlocks"
    const val LIGHTS = "v_lights"
    const val GEAR = "v_toggle_landing_system"

    fun allowed(actions: List<ActionItem>, name: String): Boolean = actions.any { it.name == name }
}


data class TrackedShipIndicators(
    val vtol: Boolean = false,
    val gear: Boolean = false,
    val doorsOpen: Boolean = false,
    val doorsLocked: Boolean = true,
    val vtolEstimated: Boolean = false,
    val gearEstimated: Boolean = false,
    val doorsOpenEstimated: Boolean = false,
    val doorsLockedEstimated: Boolean = false,
    val portsLocked: Boolean = false
) {
    /** Badges shown on the Ship tab quick controls. VTOL and port estimates stay silent. */
    fun quickControlBadge(control: String): String? = when (control) {
        "Gear" -> if (gearEstimated) "EST" else null
        "Doors" -> if (doorsOpenEstimated) "EST" else null
        else -> null
    }
}

object ShipControlResolver {
    fun isDeployed(state: String): Boolean = state == "DEPLOYED" || state == "DEPLOYING"
    fun isKnown(state: String): Boolean = state.isNotBlank() && state != "UNSPECIFIED"

    /**
     * Telemetry reports only door locks, never component-port locks.
     * Always toggle the ports; never infer a direction from door state or from a local estimate.
     * Ship Overview disables this action if the game does not currently allow it.
     */
    fun resolvePortLockAction(): String = ShipOverviewActions.LOCKS
}

/**
 * Resolves live ship indicator states from telemetry and falls back to local press tracking
 * only when the game/ship reports UNSPECIFIED for an optional field (such as VTOL or doors).
 */
class ShipIndicatorTracker {
    private val lock = Any()
    private var lastShipName: String? = null
    private var localVtol = false
    private var localGear = false
    private var localDoorsOpen = false
    private var localDoorsLocked = true
    private var localPortsLocked = false
    private var lastVehicle: VehiclePayload? = null

    private data class LocalState(
        val vtol: Boolean,
        val gear: Boolean,
        val doorsOpen: Boolean,
        val doorsLocked: Boolean,
        val portsLocked: Boolean
    )

    private data class PendingEstimate(val actionName: String, val before: LocalState)

    // Estimates changed by sent actions that the game has not confirmed yet (oldest first).
    private val pending = ArrayDeque<PendingEstimate>()

    private fun localState() = LocalState(localVtol, localGear, localDoorsOpen, localDoorsLocked, localPortsLocked)

    private fun restore(s: LocalState) {
        localVtol = s.vtol
        localGear = s.gear
        localDoorsOpen = s.doorsOpen
        localDoorsLocked = s.doorsLocked
        localPortsLocked = s.portsLocked
    }

    fun onTelemetry(vehicle: VehiclePayload?): TrackedShipIndicators = synchronized(lock) {
        lastVehicle = vehicle
        if (vehicle == null) {
            resetLocked()
            return@synchronized TrackedShipIndicators()
        }
        val name = vehicle.name.ifBlank { vehicle.type }
        if (lastShipName != null && lastShipName != name) {
            localVtol = false
            localGear = false
            localDoorsOpen = false
            localDoorsLocked = true
            localPortsLocked = false
            pending.clear()
        }
        lastShipName = name

        if (ShipControlResolver.isKnown(vehicle.vtol)) localVtol = ShipControlResolver.isDeployed(vehicle.vtol)
        if (ShipControlResolver.isKnown(vehicle.gear)) localGear = ShipControlResolver.isDeployed(vehicle.gear)
        if (ShipControlResolver.isKnown(vehicle.doorsOpen)) localDoorsOpen = vehicle.doorsOpen == "OPENED"
        if (ShipControlResolver.isKnown(vehicle.doorsLocked)) localDoorsLocked = vehicle.doorsLocked == "LOCKED"

        snapshot(vehicle)
    }

    fun onActionSent(actionName: String): TrackedShipIndicators = synchronized(lock) {
        if (actionName in ESTIMATE_ACTIONS) {
            pending.addLast(PendingEstimate(actionName, localState()))
            while (pending.size > MAX_PENDING) pending.removeFirst()
        }
        when (actionName) {
            "v_vtol_toggle" -> localVtol = !localVtol
            "v_vtol_on" -> localVtol = true
            "v_vtol_off" -> localVtol = false
            "v_toggle_landing_system" -> localGear = !localGear
            "v_deploy_landing_system" -> localGear = true
            "v_retract_landing_system" -> localGear = false
            "v_toggle_all_doors" -> localDoorsOpen = !localDoorsOpen
            "v_open_all_doors" -> localDoorsOpen = true
            "v_close_all_doors" -> localDoorsOpen = false
            "v_toggle_all_doorlocks" -> localDoorsLocked = !localDoorsLocked
            "v_lock_all_doors" -> localDoorsLocked = true
            "v_unlock_all_doors" -> localDoorsLocked = false
            "v_toggle_all_portlocks" -> localPortsLocked = !localPortsLocked
            "v_lock_all_ports" -> localPortsLocked = true
            "v_unlock_all_ports" -> localPortsLocked = false
        }
        snapshot(lastVehicle)
    }

    /**
     * The game rejected [actionName]: restore the estimate from before that action was sent.
     * Works for toggles and for explicit on/off, deploy/retract, open/close and lock/unlock actions.
     */
    fun onActionFailed(actionName: String): TrackedShipIndicators = synchronized(lock) {
        val idx = pending.indexOfLast { it.actionName == actionName }
        if (idx >= 0) {
            restore(pending[idx].before)
            // Later unconfirmed estimates were applied on top of this one; drop them too.
            while (pending.size > idx) pending.removeLast()
        }
        snapshot(lastVehicle)
    }

    /** The game accepted [actionName]; its estimate no longer needs a rollback. */
    fun onActionSucceeded(actionName: String): TrackedShipIndicators = synchronized(lock) {
        val idx = pending.indexOfLast { it.actionName == actionName }
        if (idx >= 0) pending.removeAt(idx)
        snapshot(lastVehicle)
    }

    fun reset() = synchronized(lock) { resetLocked() }

    private fun resetLocked() {
        lastShipName = null
        localVtol = false
        localGear = false
        localDoorsOpen = false
        localDoorsLocked = true
        localPortsLocked = false
        pending.clear()
    }

    private fun snapshot(v: VehiclePayload?): TrackedShipIndicators {
        if (v == null) return TrackedShipIndicators()
        val vtolKnown = ShipControlResolver.isKnown(v.vtol)
        val gearKnown = ShipControlResolver.isKnown(v.gear)
        val doorsKnown = ShipControlResolver.isKnown(v.doorsOpen)
        val locksKnown = ShipControlResolver.isKnown(v.doorsLocked)
        return TrackedShipIndicators(
            vtol = if (vtolKnown) ShipControlResolver.isDeployed(v.vtol) else localVtol,
            gear = if (gearKnown) ShipControlResolver.isDeployed(v.gear) else localGear,
            doorsOpen = if (doorsKnown) v.doorsOpen == "OPENED" else localDoorsOpen,
            doorsLocked = if (locksKnown) v.doorsLocked == "LOCKED" else localDoorsLocked,
            vtolEstimated = !vtolKnown,
            gearEstimated = !gearKnown,
            doorsOpenEstimated = !doorsKnown,
            doorsLockedEstimated = !locksKnown,
            portsLocked = localPortsLocked
        )
    }

    companion object {
        private const val MAX_PENDING = 16

        /** Official action ids (actions.toml) that change a tracked ship indicator estimate. */
        val ESTIMATE_ACTIONS = setOf(
            "v_vtol_toggle", "v_vtol_on", "v_vtol_off",
            "v_toggle_landing_system", "v_deploy_landing_system", "v_retract_landing_system",
            "v_toggle_all_doors", "v_open_all_doors", "v_close_all_doors",
            "v_toggle_all_doorlocks", "v_lock_all_doors", "v_unlock_all_doors",
            "v_toggle_all_portlocks", "v_lock_all_ports", "v_unlock_all_ports"
        )
    }
}
