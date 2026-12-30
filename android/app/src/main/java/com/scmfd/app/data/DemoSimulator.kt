package com.scmfd.app.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class DemoSimulator {
    private var seq = 0L
    private var tick = 0.0
    var inSeat = true
    var healthPct = 86f
    private var oxygenPct = 98f
    private var hungerPct = 74f
    private var thirstPct = 69f
    private var speed = 212f
    private var altitude = 4150f
    private var heading = 138f
    private var h2 = 84f
    private var qtFuel = 71f
    private var hull = 94f
    private val shields = floatArrayOf(92f, 88f, 76f, 85f)
    private var gearDown = false
    private var vtol = false
    private var lights = true
    private var doorsOpen = false
    private var doorsLocked = true
    private var power = true
    private var engines = true
    private var shieldsOn = true
    private var weaponsOn = true
    private var coupled = true
    private var gSafe = true
    private var speedLim = true
    private var masterMode = "SCM"
    private var qtState = "IDLE"
    private var qtSpool = 0f
    private var qtCal = 0f
    private val pendingEvents = ArrayDeque<String>()

    fun toggleSeat() {
        inSeat = !inSeat
        pendingEvents.addLast(if (inSeat) "ACTOR_ENTER_SEAT" else "ACTOR_LEAVE_SEAT")
    }

    fun setHealth(hp: Float) {
        healthPct = hp.coerceIn(5f, 100f)
    }

    fun triggerAction(name: String): String {
        when (name) {
            "v_toggle_landing_system" -> gearDown = !gearDown
            "v_deploy_landing_system" -> gearDown = true
            "v_retract_landing_system" -> gearDown = false
            "v_vtol_toggle" -> vtol = !vtol
            "v_lights" -> lights = !lights
            "v_lights_on" -> lights = true
            "v_lights_off" -> lights = false
            "v_toggle_all_doors" -> doorsOpen = !doorsOpen
            "v_open_all_doors" -> doorsOpen = true
            "v_close_all_doors" -> doorsOpen = false
            "v_toggle_all_doorlocks" -> doorsLocked = !doorsLocked
            "v_lock_all_doors" -> doorsLocked = true
            "v_unlock_all_doors" -> doorsLocked = false
            "v_power_toggle" -> power = !power
            "v_power_set_on" -> power = true
            "v_power_set_off" -> power = false
            "v_power_toggle_thrusters" -> engines = !engines
            "v_power_toggle_shields" -> shieldsOn = !shieldsOn
            "v_power_toggle_weapons" -> weaponsOn = !weaponsOn
            "v_flightready" -> { power = true; engines = true; shieldsOn = true; weaponsOn = true }
            "v_master_mode_cycle" -> masterMode = if (masterMode == "SCM") "NAVIGATION" else "SCM"
            "v_master_mode_set_nav" -> masterMode = "NAVIGATION"
            "v_master_mode_set_scm" -> masterMode = "SCM"
            "v_toggle_qdrive_engagement" -> {
                if (qtState == "IDLE") { qtState = "ALIGNING"; qtSpool = 22f; qtCal = 18f }
                else { qtState = "IDLE"; qtSpool = 0f; qtCal = 0f }
            }
            "v_ifcs_vector_decoupling_toggle" -> coupled = !coupled
            "v_ifcs_toggle_gforce_safety" -> gSafe = !gSafe
            "v_ifcs_speed_limiter_toggle" -> speedLim = !speedLim
        }
        return "Demo executed: " + ActionLabels.formatName(name)
    }

    fun nextFrame(): TelemetryPayload {
        seq++
        tick += 0.12
        heading = (heading + 0.3f) % 360f
        if (inSeat && power && engines) {
            speed = if (masterMode == "NAVIGATION") 945f + sin(tick * 0.5).toFloat() * 30f
            else 190f + sin(tick * 0.8).toFloat() * 24f
            altitude = max(140f, altitude + sin(tick * 0.4).toFloat() * 4f)
        } else {
            speed = max(0f, speed - 14f)
        }

        for (i in 0..3) {
            shields[i] = if (shieldsOn && power && masterMode == "SCM")
                min(100f, shields[i] + 0.15f) else max(0f, shields[i] - 0.7f)
        }

        if (qtState == "ALIGNING") {
            qtSpool = min(100f, qtSpool + 4f)
            qtCal = min(100f, qtCal + 3f)
            if (qtSpool >= 100f && qtCal >= 100f) qtState = "TRAVELING"
        } else if (qtState == "TRAVELING") {
            qtFuel = max(5f, qtFuel - 0.04f)
        }

        val evs: List<String>? = if (pendingEvents.isEmpty()) null else buildList<String> {
            while (pendingEvents.isNotEmpty()) add(pendingEvents.removeFirst())
        }

        return TelemetryPayload(
            seq = seq,
            gameTimeMs = System.currentTimeMillis(),
            gameState = "IN_GAME",
            simulatorMode = true,
            fps = 112.4f + sin(tick).toFloat() * 3f,
            pingMs = 22f,
            shardName = "demo_local",
            actor = ActorPayload(
                playerName = "ShaiDead",
                locomotion = if (inSeat) "SEATED" else "ON_FOOT",
                crewRole = if (inSeat) "PILOT" else "UNSPECIFIED",
                seatName = if (inSeat) "Pilot Seat" else "",
                operatorMode = if (inSeat) (if (masterMode == "NAVIGATION") "QUANTUM_NAVIGATION" else "FLIGHT") else null,
                uecBalance = 4_825_400L,
                crimeStat = 0,
                location = "Stanton / Crusader / Orison",
                jurisdiction = "Crusader",
                armisticeZone = !inSeat,
                healthPct = healthPct,
                oxygenPct = oxygenPct,
                hungerPct = hungerPct,
                thirstPct = thirstPct,
                bodyTempC = 37.1f,
                heartRate = when {
                    healthPct < 25f -> 132f
                    healthPct < 50f -> 98f
                    else -> 74f
                },
                gravity = if (inSeat) 1.0f else 0.92f,
                pressure = 1.0f,
                externalTempC = if (inSeat) -185.0f else 18.4f,
                radiation = 0.02f,
                breathable = true,
                contract = ContractPayload(
                    title = "Vanduul-Tech Smugglers",
                    giver = "InterSec Defense Solutions",
                    objective = "Neutralize smuggler escort and secure manifest",
                    completed = 2,
                    total = 3
                )
            ),
            vehicle = if (inSeat) VehiclePayload(
                name = "Anvil F8C Lightning PYAM Exec",
                manufacturer = "Anvil Aerospace",
                hullPct = hull,
                shieldPct = shields.average().toFloat(),
                shieldFaces = shields.toList(),
                speed = speed,
                altitude = altitude,
                radarAltitude = altitude * 0.85f,
                verticalSpeed = sin(tick * 0.4).toFloat() * 12f,
                heading = heading,
                hydrogenPct = h2,
                quantumFuelPct = qtFuel,
                boostPct = 88f,
                gForce = 1.0f + abs(sin(tick * 0.7).toFloat()) * 1.3f,
                masterMode = masterMode,
                masterModeSpooled = true,
                qtState = qtState,
                qtSpoolPct = qtSpool,
                qtCalibrationPct = qtCal,
                qtDestination = if (qtState == "ALIGNING" || qtState == "TRAVELING") "Port Tressler" else null,
                qtEtaSeconds = if (qtState == "TRAVELING") 42f else null,
                gear = if (gearDown) "DEPLOYED" else "RETRACTED",
                vtol = if (vtol) "DEPLOYED" else "RETRACTED",
                lightsOn = lights,
                doorsOpen = if (doorsOpen) "OPENED" else "CLOSED",
                doorsLocked = if (doorsLocked) "LOCKED" else "UNLOCKED",
                powerOn = power,
                enginesOn = engines,
                shieldsOn = shieldsOn,
                weaponsOn = weaponsOn,
                coupled = coupled,
                gSafe = gSafe,
                speedLimiter = speedLim,
                warnings = if (shields.any { it < 35f }) listOf("SHLD") else emptyList()
            ) else null,
            events = evs
        )
    }
}
