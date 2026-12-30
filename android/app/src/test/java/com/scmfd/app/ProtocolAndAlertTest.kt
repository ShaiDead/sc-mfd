package com.scmfd.app

import com.scmfd.app.data.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ProtocolAndAlertTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun healthAlertEvaluator_checksWarningAndCriticalThresholds() {
        val t = AlertThresholds(warningPct = 50f, criticalPct = 25f)
        assertEquals(HealthAlertLevel.NONE, HealthAlertEvaluator.evaluate(80f, t))
        assertEquals(HealthAlertLevel.NONE, HealthAlertEvaluator.evaluate(50f, t))
        assertEquals(HealthAlertLevel.WARNING, HealthAlertEvaluator.evaluate(49.9f, t))
        assertEquals(HealthAlertLevel.WARNING, HealthAlertEvaluator.evaluate(25f, t))
        assertEquals(HealthAlertLevel.CRITICAL, HealthAlertEvaluator.evaluate(24.9f, t))
        assertEquals(HealthAlertLevel.CRITICAL, HealthAlertEvaluator.evaluate(5f, t))

        assertTrue(HealthAlertEvaluator.shouldTriggerCue(HealthAlertLevel.NONE, HealthAlertLevel.WARNING))
        assertTrue(HealthAlertEvaluator.shouldTriggerCue(HealthAlertLevel.WARNING, HealthAlertLevel.CRITICAL))
        assertFalse(HealthAlertEvaluator.shouldTriggerCue(HealthAlertLevel.WARNING, HealthAlertLevel.WARNING))
        assertFalse(HealthAlertEvaluator.shouldTriggerCue(HealthAlertLevel.CRITICAL, HealthAlertLevel.WARNING))
    }

    @Test
    fun defaultActionCatalog_has193OfficialActionsAnd34Emotes() {
        assertEquals(193, DefaultActionCatalog.all.size)
        val emotes = DefaultActionCatalog.all.filter { it.category == "player_emotes" }
        assertEquals(34, emotes.size)
        assertTrue(DefaultActionCatalog.all.any { it.name == "v_invoke_ping" && it.holdable })
        assertEquals("Military", EmoteGroups.groupOf("emote_salute"))
        assertEquals("At Ease", EmoteGroups.displayLabel("emote_atease"))
    }

    @Test
    fun pairingQrPayload_deserializesCorrectly() {
        val raw = """{"v":1,"host":"192.168.1.50","port":29430,"fp":"ABCDEF0123456789","pair":"SECRET99"}"""
        val qr = json.decodeFromString(PairingQrPayload.serializer(), raw)
        assertEquals("192.168.1.50", qr.host)
        assertEquals(29430, qr.port)
        assertEquals("ABCDEF0123456789", qr.fp)
        assertEquals("SECRET99", qr.pair)
    }

    @Test
    fun telemetryPayload_deserializesShieldFacesAndActorVitals() {
        val raw = """{
          "type":"telemetry","seq":42,"gameState":"IN_GAME",
          "actor":{"playerName":"ShaiDead","locomotion":"SEATED","healthPct":42.5,"oxygenPct":95.0,"hungerPct":70.0,"thirstPct":60.0},
          "vehicle":{"name":"Anvil F8C Lightning","hullPct":91.0,"shieldPct":82.5,"shieldFaces":[90.0,80.0,75.0,85.0],"masterMode":"SCM"}
        }"""
        val payload = json.decodeFromString(TelemetryPayload.serializer(), raw)
        assertEquals(42L, payload.seq)
        assertEquals(42.5f, payload.actor!!.healthPct, 0.01f)
        assertEquals(listOf(90f, 80f, 75f, 85f), payload.vehicle!!.shieldFaces)
    }
}
