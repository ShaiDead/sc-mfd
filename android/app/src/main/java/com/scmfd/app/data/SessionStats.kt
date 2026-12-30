package com.scmfd.app.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class SessionStats(
    val id: String = UUID.randomUUID().toString(),
    val startedAtMs: Long,
    val lastSeenMs: Long = startedAtMs,
    val playerName: String = "",
    val auecEarned: Long = 0,
    val auecDecreases: Long = 0,
    val estimatedContracts: Int = 0,
    val playTimeMs: Long = 0,
    val deaths: Int = 0
)

@Serializable
data class SessionHistory(
    val current: SessionStats? = null,
    val history: List<SessionStats> = emptyList()
)

class SessionTracker(restored: SessionHistory = SessionHistory()) {
    var data: SessionHistory = restored
        private set

    private var balance: Long? = null
    private var contract: ContractPayload? = null
    private var hasActor = false
    private var previousLiveMs: Long? = null
    private var lastSeq: Long? = null
    private var lastGameTime: Long? = null
    private var lastSourceSimulator: Boolean? = null

    private data class Pending(val time: Long)
    private var pendingContract: Pending? = null
    private var pendingIncome: Pending? = null

    init {
        // A new app process starts a new session; preserve the previous one.
        endSession()
    }

    fun interrupt() {
        previousLiveMs = null
        hasActor = false
        contract = null
        pendingContract = null
        pendingIncome = null
        lastSeq = null
        lastGameTime = null
    }

    fun endSession() {
        val c = data.current
        data = SessionHistory(
            current = null,
            history = if (c == null) data.history else (listOf(c) + data.history).take(MAX_HISTORY)
        )
        balance = null
        interrupt()
    }

    fun clearHistory() {
        data = data.copy(history = emptyList())
    }

    fun deleteHistory(id: String) {
        data = data.copy(history = data.history.filterNot { it.id == id })
    }

    /** Returns true when a discrete statistic changed and should be saved promptly. */
    fun update(t: TelemetryPayload, nowMs: Long, wallMs: Long): Boolean {
        if (lastSourceSimulator != null && lastSourceSimulator != t.simulatorMode) endSession()
        lastSourceSimulator = t.simulatorMode

        if (t.gameState == "FRONT_END") {
            val had = data.current != null
            endSession()
            return had
        }

        val a = t.actor
        val events = t.events.orEmpty()
        val deathsInFrame = events.count { it == "ACTOR_DEAD" || it == "ACTOR_DEATH" }
        val inGame = t.gameState == "IN_GAME"

        if (!inGame || (a == null && deathsInFrame == 0)) {
            // Loading and respawn transitions are not counted as play time.
            previousLiveMs = null
            if (!inGame) {
                hasActor = false
                contract = null
                pendingContract = null
                pendingIncome = null
            }
            return false
        }

        if (t.seq > 0 && lastSeq == t.seq && lastGameTime == t.gameTimeMs) return false
        lastSeq = t.seq
        lastGameTime = t.gameTimeMs

        if (a != null && a.playerName.isNotBlank()) {
            val previousName = data.current?.playerName.orEmpty()
            if (previousName.isNotBlank() && previousName != a.playerName) endSession()
        }

        var s = data.current ?: SessionStats(startedAtMs = wallMs)
        val before = data.current
        s = s.copy(
            lastSeenMs = wallMs,
            playerName = a?.playerName?.takeIf { it.isNotBlank() } ?: s.playerName,
            playTimeMs = s.playTimeMs + (previousLiveMs?.let { (nowMs - it).takeIf { d -> d in 0..3000 } } ?: 0L)
        )
        previousLiveMs = if (a != null) nowMs else null

        if (deathsInFrame > 0) {
            s = s.copy(deaths = s.deaths + deathsInFrame)
            pendingContract = null
            pendingIncome = null
        }

        if (a != null && a.stateAvailable) {
            val oldBalance = balance
            balance = a.uecBalance
            val delta = if (oldBalance != null) a.uecBalance - oldBalance else 0L
            if (delta > 0) s = s.copy(auecEarned = s.auecEarned + delta)
            if (delta < 0) s = s.copy(auecDecreases = s.auecDecreases - delta)

            if (pendingContract?.let { nowMs - it.time > CONTRACT_WINDOW_MS } == true) pendingContract = null
            if (pendingIncome?.let { nowMs - it.time > CONTRACT_WINDOW_MS } == true) pendingIncome = null

            val previousContract = contract
            val currentContract = a.contract
            val ended = hasActor && previousContract != null &&
                (currentContract == null ||
                    previousContract.title != currentContract.title ||
                    previousContract.giver != currentContract.giver)

            if (deathsInFrame == 0) {
                if (ended) pendingContract = Pending(nowMs)
                if (delta > 0 && previousLiveMs != null) pendingIncome = Pending(nowMs)
                if (pendingContract != null && pendingIncome != null) {
                    s = s.copy(estimatedContracts = s.estimatedContracts + 1)
                    pendingContract = null
                    pendingIncome = null
                }
            }
            // Don't associate income received before any contract was observed.
            if (!ended && currentContract == null && previousContract == null && pendingContract == null) {
                pendingIncome = null
            }
            contract = currentContract
            hasActor = true
        } else if (a == null) {
            hasActor = false
            contract = null
            pendingContract = null
            pendingIncome = null
        }

        data = data.copy(current = s)
        return before == null || before.auecEarned != s.auecEarned ||
            before.auecDecreases != s.auecDecreases ||
            before.estimatedContracts != s.estimatedContracts ||
            before.deaths != s.deaths
    }

    companion object {
        const val CONTRACT_WINDOW_MS = 10_000L
        const val MAX_HISTORY = 500
    }
}

enum class ZoneAlert { CRIME_INCREASED, CRIME_DECREASED, ARMISTICE_ENTERED, ARMISTICE_LEFT }

data class ZoneAlertMessage(val type: ZoneAlert, val text: String)

class ZoneAlertTracker {
    private var crime: Int? = null
    private var armistice: Boolean? = null
    private var player: String = ""

    fun reset() {
        crime = null
        armistice = null
        player = ""
    }

    fun update(t: TelemetryPayload?): List<ZoneAlertMessage> {
        val a = t?.actor
        if (t == null || t.gameState != "IN_GAME" || a == null || !a.stateAvailable) {
            reset()
            return emptyList()
        }
        if (player.isNotBlank() && a.playerName.isNotBlank() && player != a.playerName) reset()
        player = a.playerName
        val result = mutableListOf<ZoneAlertMessage>()
        crime?.let { old ->
            if (a.crimeStat > old) result += ZoneAlertMessage(ZoneAlert.CRIME_INCREASED, "CrimeStat increased: " + old + " → " + a.crimeStat)
            else if (a.crimeStat < old) result += ZoneAlertMessage(ZoneAlert.CRIME_DECREASED, "CrimeStat decreased: " + old + " → " + a.crimeStat)
        }
        armistice?.let { old ->
            if (old != a.armisticeZone) {
                result += if (a.armisticeZone)
                    ZoneAlertMessage(ZoneAlert.ARMISTICE_ENTERED, "Entered armistice zone")
                else ZoneAlertMessage(ZoneAlert.ARMISTICE_LEFT, "Left armistice zone")
            }
        }
        crime = a.crimeStat
        armistice = a.armisticeZone
        return result
    }
}
