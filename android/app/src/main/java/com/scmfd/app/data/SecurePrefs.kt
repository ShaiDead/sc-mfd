package com.scmfd.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class PairingConfig(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val deviceId: String,
    val token: String
)

data class AppSettings(
    val warningHpPct: Float = 50f,
    val criticalHpPct: Float = 25f,
    val hapticsEnabled: Boolean = true,
    val keepScreenOn: Boolean = true,
    val autoSwitchScreen: Boolean = true,
    val biometricLock: Boolean = false,
    val demoMode: Boolean = true,
    val crimeStatAlerts: Boolean = true,
    val armisticeAlerts: Boolean = true,
    val quantumArrivalAlerts: Boolean = true,
    val landingAlerts: Boolean = true,
    val screenFlashEnabled: Boolean = true,
    val landingAltitudeM: Float = 150f,
    val landingCooldownSeconds: Int = 12,
    val textSizePct: Float = 100f
)

class SecurePrefs(context: Context) {
    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "scmfd_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("scmfd_fallback_prefs", Context.MODE_PRIVATE)
    }

    fun loadPairing(): PairingConfig? {
        val host = prefs.getString("pair_host", null) ?: return null
        val fp = prefs.getString("pair_fp", null) ?: return null
        val devId = prefs.getString("pair_dev_id", null) ?: return null
        val token = prefs.getString("pair_token", null) ?: return null
        val port = prefs.getInt("pair_port", 29430)
        return PairingConfig(host, port, fp, devId, token)
    }

    fun savePairing(cfg: PairingConfig) {
        prefs.edit()
            .putString("pair_host", cfg.host)
            .putInt("pair_port", cfg.port)
            .putString("pair_fp", cfg.fingerprint)
            .putString("pair_dev_id", cfg.deviceId)
            .putString("pair_token", cfg.token)
            .apply()
    }

    fun clearPairing() {
        prefs.edit()
            .remove("pair_host")
            .remove("pair_port")
            .remove("pair_fp")
            .remove("pair_dev_id")
            .remove("pair_token")
            .apply()
    }

    fun loadSettings(): AppSettings = AppSettings(
        warningHpPct = prefs.getFloat("warn_hp", 50f),
        criticalHpPct = prefs.getFloat("crit_hp", 25f),
        hapticsEnabled = prefs.getBoolean("haptics", true),
        keepScreenOn = prefs.getBoolean("keep_screen_on", true),
        autoSwitchScreen = prefs.getBoolean("auto_switch", true),
        biometricLock = prefs.getBoolean("bio_lock", false),
        demoMode = prefs.getBoolean("demo_mode", loadPairing() == null),
        crimeStatAlerts = prefs.getBoolean("crime_stat_alerts", true),
        armisticeAlerts = prefs.getBoolean("armistice_alerts", true),
        quantumArrivalAlerts = prefs.getBoolean("qt_arrival_alerts", true),
        landingAlerts = prefs.getBoolean("landing_alerts", true),
        screenFlashEnabled = prefs.getBoolean("screen_flash", true),
        landingAltitudeM = prefs.getFloat("landing_alt_m", 150f),
        landingCooldownSeconds = prefs.getInt("landing_cooldown_s", 12),
        textSizePct = prefs.getFloat("text_size_pct", 100f).coerceIn(90f, 150f)
    )

    fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putFloat("warn_hp", s.warningHpPct)
            .putFloat("crit_hp", s.criticalHpPct)
            .putBoolean("haptics", s.hapticsEnabled)
            .putBoolean("keep_screen_on", s.keepScreenOn)
            .putBoolean("auto_switch", s.autoSwitchScreen)
            .putBoolean("bio_lock", s.biometricLock)
            .putBoolean("demo_mode", s.demoMode)
            .putBoolean("crime_stat_alerts", s.crimeStatAlerts)
            .putBoolean("armistice_alerts", s.armisticeAlerts)
            .putBoolean("qt_arrival_alerts", s.quantumArrivalAlerts)
            .putBoolean("landing_alerts", s.landingAlerts)
            .putBoolean("screen_flash", s.screenFlashEnabled)
            .putFloat("landing_alt_m", s.landingAltitudeM)
            .putInt("landing_cooldown_s", s.landingCooldownSeconds)
            .putFloat("text_size_pct", s.textSizePct.coerceIn(90f, 150f))
            .apply()
    }

    fun loadFavoriteEmotes(): Set<String> =
        prefs.getStringSet("fav_emotes", setOf("emote_salute", "emote_wave", "emote_dance", "emote_sit"))
            ?.toSet() ?: emptySet()

    fun saveFavoriteEmotes(favs: Set<String>) {
        prefs.edit().putStringSet("fav_emotes", favs).apply()
    }
}
