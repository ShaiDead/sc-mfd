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
    const val LOCKS = "v_toggle_all_doorlocks"
    const val LIGHTS = "v_lights"
    const val GEAR = "v_toggle_landing_system"

    fun allowed(actions: List<ActionItem>, name: String): Boolean = actions.any { it.name == name }
}
