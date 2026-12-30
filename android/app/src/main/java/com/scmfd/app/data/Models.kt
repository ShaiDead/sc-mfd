package com.scmfd.app.data

import kotlinx.serialization.Serializable

@Serializable
data class TelemetryPayload(
    val type: String = "telemetry",
    val seq: Long = 0,
    val gameTimeMs: Long = 0,
    val gameState: String = "IN_GAME",
    val menuOpen: Boolean = false,
    val simulatorMode: Boolean = false,
    val fps: Float? = null,
    val pingMs: Float? = null,
    val shardName: String? = null,
    val actor: ActorPayload? = null,
    val vehicle: VehiclePayload? = null,
    val events: List<String>? = null
)

@Serializable
data class ActorPayload(
    val playerName: String = "",
    val locomotion: String = "ON_FOOT",
    val crewRole: String = "UNSPECIFIED",
    val seatName: String = "",
    val operatorMode: String? = null,
    val uecBalance: Long = 0,
    val crimeStat: Int = 0,
    val location: String = "",
    val jurisdiction: String? = null,
    val armisticeZone: Boolean = false,
    val healthPct: Float = 100f,
    val oxygenPct: Float = 100f,
    val hungerPct: Float = 100f,
    val thirstPct: Float = 100f,
    val bodyTempC: Float = 37f,
    val heartRate: Float = 72f,
    val gravity: Float = 1f,
    val pressure: Float = 1f,
    val intoxication: Int = 0,
    val externalTempC: Float = 20f,
    val radiation: Float = 0f,
    val breathable: Boolean = true,
    val contract: ContractPayload? = null,
    val stateAvailable: Boolean = true
)

@Serializable
data class ContractPayload(
    val title: String = "",
    val giver: String = "",
    val objective: String = "",
    val completed: Int = 0,
    val total: Int = 0
)

@Serializable
data class VehiclePayload(
    val name: String = "",
    val manufacturer: String = "",
    val type: String = "SPACESHIP",
    val hullPct: Float = 100f,
    val shieldPct: Float = 0f,
    val shieldFaces: List<Float> = emptyList(),
    val speed: Float = 0f,
    val altitude: Float? = null,
    val radarAltitude: Float = 0f,
    val verticalSpeed: Float = 0f,
    val heading: Float = 0f,
    val hydrogenPct: Float = 0f,
    val quantumFuelPct: Float? = null,
    val boostPct: Float = 0f,
    val boostEngaged: Boolean = false,
    val gForce: Float? = null,
    val masterMode: String = "SCM",
    val masterModeSpooled: Boolean = true,
    val qtState: String = "IDLE",
    val qtSpoolPct: Float = 0f,
    val qtCalibrationPct: Float = 0f,
    val qtDestination: String? = null,
    val qtEtaSeconds: Float? = null,
    val qtRemainingDistM: Double? = null,
    val gear: String = "RETRACTED",
    val vtol: String = "UNSPECIFIED",
    val isLanded: Boolean = false,
    val lightsOn: Boolean = false,
    val doorsOpen: String = "CLOSED",
    val doorsLocked: String = "LOCKED",
    val powerOn: Boolean = false,
    val enginesOn: Boolean = false,
    val shieldsOn: Boolean = false,
    val weaponsOn: Boolean = false,
    val coupled: Boolean = true,
    val gSafe: Boolean = true,
    val speedLimiter: Boolean = false,
    val cruise: Boolean = false,
    val warnings: List<String> = emptyList()
)

@Serializable
data class ActionItem(
    val name: String,
    val category: String,
    val holdable: Boolean = false
)

@Serializable
data class LogEntryPayload(
    val type: String = "log_entry",
    val timestampMs: Long = System.currentTimeMillis(),
    val source: String = "telemetry",
    val level: String = "info",
    val message: String = ""
)

@Serializable
data class PairingQrPayload(
    val v: Int = 1,
    val host: String,
    val port: Int = 29430,
    val fp: String,
    val pair: String
)

enum class HealthAlertLevel {
    NONE, WARNING, CRITICAL
}

data class AlertThresholds(
    val warningPct: Float = 50f,
    val criticalPct: Float = 25f
)

object HealthAlertEvaluator {
    fun evaluate(healthPct: Float, thresholds: AlertThresholds): HealthAlertLevel {
        val crit = thresholds.criticalPct.coerceIn(5f, 90f)
        val warn = thresholds.warningPct.coerceIn(crit + 5f, 95f)
        return when {
            healthPct < crit -> HealthAlertLevel.CRITICAL
            healthPct < warn -> HealthAlertLevel.WARNING
            else -> HealthAlertLevel.NONE
        }
    }

    fun shouldTriggerCue(previous: HealthAlertLevel, current: HealthAlertLevel): Boolean {
        return current != HealthAlertLevel.NONE && current.ordinal > previous.ordinal
    }
}

object EmoteGroups {
    private val map = mapOf(
        "emote_greet" to "Greetings",
        "emote_wave" to "Greetings",
        "emote_bow" to "Greetings",
        "emote_come" to "Greetings",
        "emote_wait" to "Greetings",
        "emote_salute" to "Military",
        "emote_attention" to "Military",
        "emote_atease" to "Military",
        "emote_point" to "Military",
        "emote_launch" to "Military",
        "emote_cheer" to "Social",
        "emote_clap" to "Social",
        "emote_dance" to "Social",
        "emote_laugh" to "Social",
        "emote_flirt" to "Social",
        "emote_whistle" to "Social",
        "emote_agree" to "Reactions",
        "emote_disagree" to "Reactions",
        "emote_angry" to "Reactions",
        "emote_blah" to "Reactions",
        "emote_bored" to "Reactions",
        "emote_burp" to "Reactions",
        "emote_chicken" to "Reactions",
        "emote_cry" to "Reactions",
        "emote_failure" to "Reactions",
        "emote_gasp" to "Reactions",
        "emote_gloat" to "Reactions",
        "emote_rude" to "Reactions",
        "emote_smell" to "Reactions",
        "emote_taunt" to "Reactions",
        "emote_threaten" to "Reactions",
        "emote_flex" to "Poses",
        "emote_sit" to "Poses",
        "emote_sleep" to "Poses"
    )

    val allCategories = listOf("All", "Favorites", "Greetings", "Military", "Social", "Reactions", "Poses")

    fun groupOf(actionName: String): String = map[actionName] ?: "Other"

    fun displayLabel(actionName: String): String {
        val raw = actionName.removePrefix("emote_")
        return when (raw) {
            "atease" -> "At Ease"
            else -> raw.replaceFirstChar { it.uppercase() }
        }
    }
}

object ActionLabels {
    fun formatName(name: String): String {
        val clean = name
            .removePrefix("v_")
            .removePrefix("pc_pit_")
            .removePrefix("foip_")
            .replace('_', ' ')
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
        return clean.split(' ').filter { it.isNotBlank() }
            .joinToString(" ") { w ->
                when (w.lowercase()) {
                    "ifcs", "vtol", "hud", "esp", "atc", "hmd", "nav", "scm", "ui", "pip" -> w.uppercase()
                    "qdrive" -> "Quantum Drive"
                    "gsafe" -> "G-Safe"
                    else -> w.replaceFirstChar { it.uppercase() }
                }
            }
    }

    fun formatCategory(cat: String): String = when (cat) {
        "spaceship_movement" -> "Flight & IFCS"
        "spaceship_power" -> "Ship Power"
        "seat_general" -> "Doors, Modes & Seat"
        "spaceship_quantum" -> "Quantum Drive"
        "lights_controller" -> "Ship Lights"
        "spaceship_radar" -> "Radar & Ping"
        "spaceship_scanning" -> "Scanning"
        "spaceship_weapons" -> "Weapon Systems"
        "spaceship_mining" -> "Mining"
        "spaceship_salvage" -> "Salvage & Tractor"
        "spaceship_docking" -> "Docking"
        "spaceship_general" -> "Ship General"
        "spaceship_target_hailing" -> "Comms & Hail"
        "player" -> "Player & Suit"
        "player_choice" -> "Inventory"
        "player_input_optical_tracking" -> "FOIP & Headtrack"
        "player_emotes" -> "Emotes"
        else -> formatName(cat)
    }
}

object DefaultActionCatalog {
    val all: List<ActionItem> = listOf(
        ActionItem("v_lights", "lights_controller", false),
        ActionItem("v_lights_off", "lights_controller", false),
        ActionItem("v_lights_on", "lights_controller", false),
        ActionItem("mobiglas", "player", false),
        ActionItem("toggleEquipHelmet", "player", false),
        ActionItem("toggle_flashlight", "player", false),
        ActionItem("v_starmap", "player", false),
        ActionItem("visor_wipe", "player", false),
        ActionItem("pc_pit_inventory", "player_choice", false),
        ActionItem("emote_agree", "player_emotes", false),
        ActionItem("emote_angry", "player_emotes", false),
        ActionItem("emote_atease", "player_emotes", false),
        ActionItem("emote_attention", "player_emotes", false),
        ActionItem("emote_blah", "player_emotes", false),
        ActionItem("emote_bored", "player_emotes", false),
        ActionItem("emote_bow", "player_emotes", false),
        ActionItem("emote_burp", "player_emotes", false),
        ActionItem("emote_cheer", "player_emotes", false),
        ActionItem("emote_chicken", "player_emotes", false),
        ActionItem("emote_clap", "player_emotes", false),
        ActionItem("emote_come", "player_emotes", false),
        ActionItem("emote_cry", "player_emotes", false),
        ActionItem("emote_dance", "player_emotes", false),
        ActionItem("emote_disagree", "player_emotes", false),
        ActionItem("emote_failure", "player_emotes", false),
        ActionItem("emote_flex", "player_emotes", false),
        ActionItem("emote_flirt", "player_emotes", false),
        ActionItem("emote_gasp", "player_emotes", false),
        ActionItem("emote_gloat", "player_emotes", false),
        ActionItem("emote_greet", "player_emotes", false),
        ActionItem("emote_laugh", "player_emotes", false),
        ActionItem("emote_launch", "player_emotes", false),
        ActionItem("emote_point", "player_emotes", false),
        ActionItem("emote_rude", "player_emotes", false),
        ActionItem("emote_salute", "player_emotes", false),
        ActionItem("emote_sit", "player_emotes", false),
        ActionItem("emote_sleep", "player_emotes", false),
        ActionItem("emote_smell", "player_emotes", false),
        ActionItem("emote_taunt", "player_emotes", false),
        ActionItem("emote_threaten", "player_emotes", false),
        ActionItem("emote_wait", "player_emotes", false),
        ActionItem("emote_wave", "player_emotes", false),
        ActionItem("emote_whistle", "player_emotes", false),
        ActionItem("foip_cyclechannel", "player_input_optical_tracking", false),
        ActionItem("foip_pushtotalk", "player_input_optical_tracking", true),
        ActionItem("foip_pushtotalk_proximity", "player_input_optical_tracking", true),
        ActionItem("foip_viewownplayer", "player_input_optical_tracking", true),
        ActionItem("headtrack_enabled", "player_input_optical_tracking", false),
        ActionItem("headtrack_recenter_device", "player_input_optical_tracking", false),
        ActionItem("hmd_recenter", "player_input_optical_tracking", false),
        ActionItem("hmd_theater_mode_toggle", "player_input_optical_tracking", false),
        ActionItem("hmd_toggle", "player_input_optical_tracking", false),
        ActionItem("v_close_all_doors", "seat_general", false),
        ActionItem("v_lock_all_doors", "seat_general", false),
        ActionItem("v_lock_all_ports", "seat_general", false),
        ActionItem("v_open_all_doors", "seat_general", false),
        ActionItem("v_toggle_all_doorlocks", "seat_general", false),
        ActionItem("v_toggle_all_doors", "seat_general", false),
        ActionItem("v_toggle_all_portlocks", "seat_general", false),
        ActionItem("v_unlock_all_doors", "seat_general", false),
        ActionItem("v_unlock_all_ports", "seat_general", false),
        ActionItem("v_eject", "seat_general", false),
        ActionItem("v_emergency_exit", "seat_general", false),
        ActionItem("v_enter_remote_turret_1", "seat_general", false),
        ActionItem("v_enter_remote_turret_2", "seat_general", false),
        ActionItem("v_enter_remote_turret_3", "seat_general", false),
        ActionItem("v_light_amplification_off", "seat_general", false),
        ActionItem("v_light_amplification_on", "seat_general", false),
        ActionItem("v_light_amplification_toggle", "seat_general", false),
        ActionItem("v_operator_mode_cycle_back", "seat_general", false),
        ActionItem("v_operator_mode_cycle_forward", "seat_general", false),
        ActionItem("v_set_flight_mode", "seat_general", false),
        ActionItem("v_set_guns_mode", "seat_general", false),
        ActionItem("v_set_mining_mode", "seat_general", false),
        ActionItem("v_set_quantum_mode", "seat_general", false),
        ActionItem("v_set_refuel_mode", "seat_general", false),
        ActionItem("v_set_salvage_mode", "seat_general", false),
        ActionItem("v_set_scan_mode", "seat_general", false),
        ActionItem("v_toggle_docking_request", "spaceship_docking", false),
        ActionItem("v_flightready", "spaceship_general", false),
        ActionItem("v_self_destruct", "spaceship_general", false),
        ActionItem("v_toggle_mining_laser_type", "spaceship_mining", false),
        ActionItem("v_mining_use_consumable1", "spaceship_mining", false),
        ActionItem("v_mining_use_consumable2", "spaceship_mining", false),
        ActionItem("v_mining_use_consumable3", "spaceship_mining", false),
        ActionItem("v_mining_use_permanent_modifier", "spaceship_mining", false),
        ActionItem("v_jettison_volatile_cargo", "spaceship_mining", false),
        ActionItem("v_atc_request", "spaceship_movement", false),
        ActionItem("v_atc_loading_area_request", "spaceship_movement", false),
        ActionItem("v_toggle_landing_system", "spaceship_movement", false),
        ActionItem("v_deploy_landing_system", "spaceship_movement", false),
        ActionItem("v_retract_landing_system", "spaceship_movement", false),
        ActionItem("v_flight_advanced_hud_off", "spaceship_movement", false),
        ActionItem("v_flight_advanced_hud_on", "spaceship_movement", false),
        ActionItem("v_flight_advanced_hud_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_toggle_gforce_safety", "spaceship_movement", false),
        ActionItem("v_ifcs_gsafe_on", "spaceship_movement", false),
        ActionItem("v_ifcs_gsafe_off", "spaceship_movement", false),
        ActionItem("v_ifcs_command_off", "spaceship_movement", false),
        ActionItem("v_ifcs_command_on", "spaceship_movement", false),
        ActionItem("v_ifcs_command_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_core_off", "spaceship_movement", false),
        ActionItem("v_ifcs_core_on", "spaceship_movement", false),
        ActionItem("v_ifcs_core_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_gravity_compensation_off", "spaceship_movement", false),
        ActionItem("v_ifcs_gravity_compensation_on", "spaceship_movement", false),
        ActionItem("v_ifcs_gravity_compensation_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_proximity_assist_off", "spaceship_movement", false),
        ActionItem("v_ifcs_proximity_assist_on", "spaceship_movement", false),
        ActionItem("v_ifcs_proximity_assist_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_reset_gmeter_max", "spaceship_movement", false),
        ActionItem("v_ifcs_speed_limiter_off", "spaceship_movement", false),
        ActionItem("v_ifcs_speed_limiter_on", "spaceship_movement", false),
        ActionItem("v_ifcs_speed_limiter_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_speed_limiter_down", "spaceship_movement", true),
        ActionItem("v_ifcs_speed_limiter_up", "spaceship_movement", true),
        ActionItem("v_ifcs_stability_off", "spaceship_movement", false),
        ActionItem("v_ifcs_stability_on", "spaceship_movement", false),
        ActionItem("v_ifcs_stability_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_toggle_esp", "spaceship_movement", false),
        ActionItem("v_ifcs_vector_decoupling_off", "spaceship_movement", false),
        ActionItem("v_ifcs_vector_decoupling_on", "spaceship_movement", false),
        ActionItem("v_ifcs_vector_decoupling_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_wind_compensation_off", "spaceship_movement", false),
        ActionItem("v_ifcs_wind_compensation_on", "spaceship_movement", false),
        ActionItem("v_ifcs_wind_compensation_toggle", "spaceship_movement", false),
        ActionItem("v_ifcs_throttle_swap_mode", "spaceship_movement", false),
        ActionItem("v_ifcs_throttle_set_sticky", "spaceship_movement", false),
        ActionItem("v_ifcs_throttle_set_normal", "spaceship_movement", false),
        ActionItem("v_master_mode_cycle", "spaceship_movement", false),
        ActionItem("v_master_mode_set_nav", "spaceship_movement", false),
        ActionItem("v_master_mode_set_scm", "spaceship_movement", false),
        ActionItem("v_transform_cycle", "spaceship_movement", false),
        ActionItem("v_transform_deploy", "spaceship_movement", false),
        ActionItem("v_transform_retract", "spaceship_movement", false),
        ActionItem("v_vtol_off", "spaceship_movement", false),
        ActionItem("v_vtol_on", "spaceship_movement", false),
        ActionItem("v_vtol_toggle", "spaceship_movement", false),
        ActionItem("v_power_set_off", "spaceship_power", false),
        ActionItem("v_power_set_on", "spaceship_power", false),
        ActionItem("v_power_set_shields_off", "spaceship_power", false),
        ActionItem("v_power_set_shields_on", "spaceship_power", false),
        ActionItem("v_power_set_thrusters_off", "spaceship_power", false),
        ActionItem("v_power_set_thrusters_on", "spaceship_power", false),
        ActionItem("v_power_set_weapons_off", "spaceship_power", false),
        ActionItem("v_power_set_weapons_on", "spaceship_power", false),
        ActionItem("v_power_toggle", "spaceship_power", false),
        ActionItem("v_power_toggle_shields", "spaceship_power", false),
        ActionItem("v_power_toggle_thrusters", "spaceship_power", false),
        ActionItem("v_power_toggle_weapons", "spaceship_power", false),
        ActionItem("v_toggle_qdrive_engagement", "spaceship_quantum", false),
        ActionItem("v_invoke_ping", "spaceship_radar", true),
        ActionItem("v_salvage_toggle_gimbal_mode", "spaceship_salvage", false),
        ActionItem("v_salvage_reset_gimbal", "spaceship_salvage", false),
        ActionItem("v_salvage_increase_beam_spacing", "spaceship_salvage", false),
        ActionItem("v_salvage_decrease_beam_spacing", "spaceship_salvage", false),
        ActionItem("v_salvage_toggle_beam_spacing_axis", "spaceship_salvage", false),
        ActionItem("v_salvage_focus_all_heads", "spaceship_salvage", false),
        ActionItem("v_salvage_focus_left", "spaceship_salvage", false),
        ActionItem("v_salvage_focus_right", "spaceship_salvage", false),
        ActionItem("v_salvage_focus_fracture", "spaceship_salvage", false),
        ActionItem("v_salvage_focus_disintegrate", "spaceship_salvage", false),
        ActionItem("v_salvage_cycle_modifiers_focused", "spaceship_salvage", false),
        ActionItem("v_salvage_cycle_modifiers_left", "spaceship_salvage", false),
        ActionItem("v_salvage_cycle_modifiers_right", "spaceship_salvage", false),
        ActionItem("v_salvage_cycle_modifiers_structural", "spaceship_salvage", false),
        ActionItem("tractor_beam_vehicle_increase_distance", "spaceship_salvage", false),
        ActionItem("tractor_beam_vehicle_decrease_distance", "spaceship_salvage", false),
        ActionItem("v_scanning_trigger_scan", "spaceship_scanning", true),
        ActionItem("v_inc_scan_focus_level", "spaceship_scanning", false),
        ActionItem("v_dec_scan_focus_level", "spaceship_scanning", false),
        ActionItem("v_target_hail", "spaceship_target_hailing", false),
        ActionItem("v_weapon_gimbals_state_set_locked", "spaceship_weapons", false),
        ActionItem("v_weapon_gimbals_state_set_unlocked", "spaceship_weapons", false),
        ActionItem("v_weapon_gimbals_state_toggle", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_combination_type_set_combined_weapon_group", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_combination_type_set_single", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_combination_type_toggle", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_fade_off", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_fade_on", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_fade_toggle", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_prec_line_off", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_prec_line_on", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_prec_line_toggle", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_set_lag", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_set_lead", "spaceship_weapons", false),
        ActionItem("v_weapon_pip_toggle_lead_lag", "spaceship_weapons", false),
        ActionItem("v_weapon_staggered_fire_off", "spaceship_weapons", false),
        ActionItem("v_weapon_staggered_fire_on", "spaceship_weapons", false),
        ActionItem("v_weapon_staggered_fire_toggle", "spaceship_weapons", false),
        ActionItem("v_weapon_ui_scale_off", "spaceship_weapons", false),
        ActionItem("v_weapon_ui_scale_on", "spaceship_weapons", false),
        ActionItem("v_weapon_ui_scale_toggle", "spaceship_weapons", false)
    )
}
