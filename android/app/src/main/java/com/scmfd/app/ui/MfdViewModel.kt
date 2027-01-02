package com.scmfd.app.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.scmfd.app.data.*
import com.scmfd.app.network.PinnedWssClient
import com.scmfd.app.network.WssCallbacks
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class MfdTab(val label: String) {
    ON_FOOT("ON FOOT"),
    SHIP("SHIP"),
    CONTROLS("CONTROLS"),
    EMOTES("EMOTES"),
    OVERVIEW("OVERVIEW"),
    STATS("STATS"),
    MINING("MINING"),
    LOG("LOG"),
    SETTINGS("SETTINGS")
}

data class MfdUiState(
    val activeTab: MfdTab = MfdTab.SHIP,
    val connected: Boolean = false,
    val connectionStatus: String = "Demo Mode",
    val telemetry: TelemetryPayload = TelemetryPayload(),
    val actions: List<ActionItem> = DefaultActionCatalog.all,
    val logs: List<LogEntryPayload> = emptyList(),
    val pairing: PairingConfig? = null,
    val settings: AppSettings = AppSettings(),
    val favoriteEmotes: Set<String> = emptySet(),
    val healthAlert: HealthAlertLevel = HealthAlertLevel.NONE,
    val toastMessage: String? = null,
    val controlLayout: ControlLayout = ControlLayouts.defaults(),
    val sessionStats: SessionHistory = SessionHistory(),
    val simulatedStats: SessionHistory = SessionHistory(),
    val miningData: MiningData? = null,
    val mining: MiningOverrides = MiningOverrides(),
    val quantumCountdown: QuantumCountdown = QuantumCountdown(),
    val landingWarning: Boolean = false,
    val screenFlash: ScreenFlash? = null,
    val shipIndicators: TrackedShipIndicators = TrackedShipIndicators()
)

class MfdViewModel(app: Application) : AndroidViewModel(app), WssCallbacks {
    private val networkMonitorLock = Any()
    private val prefs = SecurePrefs(app)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val wss = PinnedWssClient(this)
    private val demo = DemoSimulator()
    private var demoJob: Job? = null
    private val seatAutoSwitch = SeatAutoSwitch()

    private val _state = MutableStateFlow(
        MfdUiState(
            pairing = prefs.loadPairing(),
            settings = prefs.loadSettings(),
            favoriteEmotes = prefs.loadFavoriteEmotes()
        )
    )
    val state: StateFlow<MfdUiState> = _state.asStateFlow()

    private val featureLock = Any()
    private val fileStore = JsonFileStore(java.io.File(app.filesDir, "mfd"))
    private val storageExecutor = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private val pendingWrites = linkedMapOf<String, () -> Unit>()
    private var writeScheduled = false
    private val zoneAlerts = ZoneAlertTracker()
    private val flightCues = FlightCueTracker()
    private val shipIndicators = ShipIndicatorTracker()
    private var flashSeq = 0L
    private var lastFlashMs: Long? = null
    private var realTracker = SessionTracker()
    private var simTracker = SessionTracker()
    private var lastStatsSave = 0L
    private var lastTelemetryMono = 0L
    private var featuresClosed = false
    private val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var observedNetwork: Network? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            synchronized(networkMonitorLock) {
                if (network != observedNetwork) {
                    observedNetwork = network
                    if (!_state.value.settings.demoMode) wss.onNetworkAvailable()
                }
            }
        }

        override fun onLost(network: Network) {
            synchronized(networkMonitorLock) {
                if (network == observedNetwork) {
                    observedNetwork = null
                    if (!_state.value.settings.demoMode) wss.onNetworkLost()
                }
            }
        }
    }
    private var networkRegistered = false

    init {
        loadFeatures()
        observedNetwork = connectivity.activeNetwork
        try {
            connectivity.registerDefaultNetworkCallback(networkCallback)
            networkRegistered = true
        } catch (e: Exception) {
            addLog("network", "warn", "Network monitoring unavailable: " + e.message)
        }
        startFeatureWatchdog()
        if (_state.value.settings.demoMode) {
            startDemoLoop()
        } else {
            _state.value.pairing?.let { wss.connect(it) }
                ?: updateStatus(false, "Not paired — open Settings to scan QR")
        }
    }

    fun selectTab(tab: MfdTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun showMessage(message: String) {
        _state.update { it.copy(toastMessage = message) }
    }

    private fun <T> loadJson(name: String, serializer: kotlinx.serialization.KSerializer<T>): T? {
        return try {
            fileStore.read(name)?.let { appJson.decodeFromString(serializer, it) }
        } catch (e: Exception) {
            runCatching {
                val f = java.io.File(getApplication<Application>().filesDir, "mfd/" + name)
                if (f.exists()) f.copyTo(java.io.File(f.parentFile, name + ".corrupt"), overwrite = true)
            }
            addLog("storage", "warn", "Could not read " + name + "; a backup was kept.")
            null
        }
    }

    private fun loadFeatures() {
        val allowed = DefaultActionCatalog.all.map { it.name }.toMutableSet()
        var layout = ControlLayouts.defaults()
        try {
            fileStore.read("controls.json")?.let { text ->
                // Live game catalogs may contain actions added after this app version.
                // Preserve locally saved names; triggering still requires the current allow-list.
                val local = appJson.decodeFromString(ControlLayout.serializer(), text)
                allowed += local.pages.flatMap { p -> p.buttons.map { it.action } }
                layout = ControlLayouts.decodeSaved(text, allowed)
            }
        } catch (e: Exception) {
            runCatching {
                val f = java.io.File(getApplication<Application>().filesDir, "mfd/controls.json")
                if (f.exists()) f.copyTo(java.io.File(f.parentFile, "controls.json.corrupt"), overwrite = true)
            }
            addLog("storage", "warn", "Could not read saved controls; a backup was kept.")
        }
        realTracker = SessionTracker(loadJson("sessions.json", SessionHistory.serializer()) ?: SessionHistory())
        val miningData = runCatching {
            val text = getApplication<Application>().assets.open("mining.json").bufferedReader().use { it.readText() }
            appJson.decodeFromString(MiningData.serializer(), text)
        }.getOrNull()
        _state.update {
            it.copy(
                controlLayout = layout,
                sessionStats = realTracker.data,
                miningData = miningData,
                mining = loadJson("mining-overrides.json", MiningOverrides.serializer()) ?: MiningOverrides()
            )
        }
        saveJson("sessions.json", SessionHistory.serializer(), realTracker.data)
    }

    private fun <T> saveJson(name: String, serializer: kotlinx.serialization.KSerializer<T>, value: T) {
        synchronized(pendingWrites) {
            if (featuresClosed) return
            pendingWrites[name] = {
                try {
                    fileStore.write(name, appJson.encodeToString(serializer, value))
                } catch (e: Exception) {
                    addLog("storage", "warn", "Could not save " + name + ": " + e.message)
                    showMessage("Could not save " + name)
                }
            }
            if (!writeScheduled) {
                writeScheduled = true
                storageExecutor.schedule({ flushWrites() }, 400, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun flushWrites() {
        val writes: List<() -> Unit>
        synchronized(pendingWrites) {
            writes = pendingWrites.values.toList()
            pendingWrites.clear()
            writeScheduled = false
        }
        writes.forEach { it() }
    }

    fun saveOnBackground() {
        synchronized(featureLock) {
            if (!featuresClosed) saveJson("sessions.json", SessionHistory.serializer(), realTracker.data)
        }
    }

    fun allowedControlActions(): Set<String> =
        (DefaultActionCatalog.all + _state.value.actions).map { it.name }.toSet()

    fun updateControlLayout(change: (ControlLayout) -> ControlLayout): Boolean = synchronized(featureLock) {
        try {
            val current = _state.value.controlLayout
            val next = change(current)
            val allowed = allowedControlActions() + current.pages.flatMap { p -> p.buttons.map { it.action } }
            val valid = ControlLayouts.validate(next, allowed)
            _state.update { it.copy(controlLayout = valid) }
            saveJson("controls.json", ControlLayout.serializer(), valid)
            true
        } catch (e: Exception) {
            showMessage(e.message ?: "Could not update controls.")
            false
        }
    }

    fun updateMining(change: (MiningOverrides) -> MiningOverrides) = synchronized(featureLock) {
        val next = change(_state.value.mining)
        _state.update { it.copy(mining = next) }
        saveJson("mining-overrides.json", MiningOverrides.serializer(), next)
    }

    private fun changeStats(simulated: Boolean, change: (SessionTracker) -> Unit) = synchronized(featureLock) {
        val tracker = if (simulated) simTracker else realTracker
        change(tracker)
        publishStats()
        if (!simulated) saveJson("sessions.json", SessionHistory.serializer(), realTracker.data)
    }

    private fun publishStats() {
        _state.update { it.copy(sessionStats = realTracker.data, simulatedStats = simTracker.data) }
    }

    fun endCurrentSession(simulated: Boolean) = changeStats(simulated) { it.endSession() }
    fun clearSessionHistory(simulated: Boolean) = changeStats(simulated) { it.clearHistory() }
    fun deleteSessionHistory(id: String, simulated: Boolean) = changeStats(simulated) { it.deleteHistory(id) }

    private fun interruptTracking() = synchronized(featureLock) {
        realTracker.interrupt()
        simTracker.interrupt()
        zoneAlerts.reset()
        flightCues.reset()
        _state.update { it.copy(quantumCountdown = QuantumCountdown(), landingWarning = false) }
    }

    fun onAppForeground() {
        if (!_state.value.settings.demoMode) wss.reconnectIfNeeded()
    }

    private fun startFeatureWatchdog() {
        viewModelScope.launch {
            while (true) {
                delay(1000)
                synchronized(featureLock) {
                    if (lastTelemetryMono != 0L && SystemClock.elapsedRealtime() - lastTelemetryMono > 3000) {
                        realTracker.interrupt()
                        simTracker.interrupt()
                        zoneAlerts.reset()
                        flightCues.reset()
                        lastTelemetryMono = 0L
                        _state.update { it.copy(quantumCountdown = QuantumCountdown(), landingWarning = false) }
                    }
                }
            }
        }
    }

    private fun recordFeatures(payload: TelemetryPayload) = synchronized(featureLock) {
        val now = SystemClock.elapsedRealtime()
        lastTelemetryMono = now
        val simulated = _state.value.settings.demoMode || payload.simulatorMode
        val tracker = if (simulated) simTracker else realTracker
        val changed = tracker.update(payload, now, System.currentTimeMillis())
        publishStats()
        if (!simulated && (changed || now - lastStatsSave >= 5000)) {
            lastStatsSave = now
            saveJson("sessions.json", SessionHistory.serializer(), realTracker.data)
        }

        val settings = _state.value.settings
        val alerts = zoneAlerts.update(payload).filter {
            when (it.type) {
                ZoneAlert.CRIME_INCREASED, ZoneAlert.CRIME_DECREASED -> settings.crimeStatAlerts
                ZoneAlert.ARMISTICE_ENTERED, ZoneAlert.ARMISTICE_LEFT -> settings.armisticeAlerts
            }
        }
        val flight = flightCues.update(
            payload,
            now,
            settings.landingAltitudeM,
            settings.landingCooldownSeconds,
            settings.quantumArrivalAlerts,
            settings.landingAlerts
        )
        val vehicle = payload.vehicle
        val alt = vehicle?.let { FlightCueTracker.altitudeOf(it) }
        val gearUp = vehicle != null && (vehicle.gear == "RETRACTED" || vehicle.gear == "RETRACTING")
        val landingWarning = settings.landingAlerts && vehicle != null && !vehicle.isLanded && gearUp &&
            alt != null && alt < settings.landingAltitudeM
        _state.update {
            it.copy(
                quantumCountdown = flightCues.countdown(now),
                landingWarning = landingWarning
            )
        }
        if (flight.isNotEmpty()) {
            flight.forEach { cue ->
                val text = if (cue == FlightCue.QUANTUM_ARRIVAL) {
                    val dest = payload.vehicle?.qtDestination
                    if (dest.isNullOrBlank()) "Quantum travel arrival" else "Arrived at " + dest
                } else "Landing gear is up and altitude is low"
                addLog("telemetry", if (cue == FlightCue.LANDING_GEAR_UP) "warn" else "info", text)
                _state.update { it.copy(toastMessage = text) }
            }
            if (settings.hapticsEnabled) {
                val pattern = if (flight.contains(FlightCue.LANDING_GEAR_UP))
                    longArrayOf(0, 220, 90, 220, 90, 320)
                else longArrayOf(0, 90, 70, 90, 70, 180)
                getVibrator()?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
            if (settings.screenFlashEnabled && lastFlashMs != null && now - lastFlashMs!! < 1500L) {
                // Avoid another brightness change, but show the latest warning on a visible overlay.
                val label = if (flight.contains(FlightCue.LANDING_GEAR_UP)) "GEAR UP" else "QUANTUM ARRIVAL"
                _state.update {
                    val visible = it.screenFlash
                    if (visible == null) it else it.copy(screenFlash = visible.copy(label = label))
                }
            } else if (settings.screenFlashEnabled) {
                lastFlashMs = now
                flashSeq++
                val landing = flight.contains(FlightCue.LANDING_GEAR_UP)
                _state.update {
                    it.copy(screenFlash = ScreenFlash(
                        id = flashSeq,
                        color = if (landing) 0xFFFF5D5D else 0xFF4FD1C5,
                        label = if (landing) "GEAR UP" else "QUANTUM ARRIVAL"
                    ))
                }
            }
        }

        if (alerts.isNotEmpty()) {
            alerts.forEach { a ->
                addLog("telemetry", if (a.type == ZoneAlert.CRIME_INCREASED || a.type == ZoneAlert.ARMISTICE_LEFT) "warn" else "info", a.text)
            }
            _state.update { it.copy(toastMessage = alerts.joinToString(" · ") { a -> a.text }) }
            if (settings.hapticsEnabled) {
                val pattern = if (alerts.any { it.type == ZoneAlert.CRIME_INCREASED })
                    longArrayOf(0, 180, 100, 180, 100, 180)
                else longArrayOf(0, 80, 100, 80)
                getVibrator()?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }

    fun clearScreenFlash(id: Long) {
        _state.update { if (it.screenFlash?.id == id) it.copy(screenFlash = null) else it }
    }

    fun clearToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    fun triggerAction(actionName: String, holdMs: Int? = null) {
        if (_state.value.settings.demoMode) {
            val msg = demo.triggerAction(actionName)
            val indicators = shipIndicators.onActionSent(actionName)
            addLog("action", "info", msg)
            _state.update { it.copy(toastMessage = msg, shipIndicators = indicators) }
            vibrateClick()
            return
        }
        val sent = wss.triggerAction(actionName, holdMs)
        if (!sent) {
            _state.update { it.copy(toastMessage = "Not connected to PC Companion") }
        } else {
            val indicators = shipIndicators.onActionSent(actionName)
            _state.update { it.copy(shipIndicators = indicators) }
            vibrateClick()
        }
    }

    fun toggleFavoriteEmote(actionName: String) {
        val next = _state.value.favoriteEmotes.toMutableSet()
        if (!next.add(actionName)) next.remove(actionName)
        prefs.saveFavoriteEmotes(next)
        _state.update { it.copy(favoriteEmotes = next) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val old = _state.value.settings
        val next = transform(old)
        prefs.saveSettings(next)
        _state.update { it.copy(settings = next, screenFlash = if (next.screenFlashEnabled) it.screenFlash else null) }

        if (old.demoMode != next.demoMode) {
            interruptTracking()
            if (next.demoMode) {
                wss.disconnect()
                startDemoLoop()
            } else {
                stopDemoLoop()
                _state.value.pairing?.let { wss.connect(it) }
                    ?: updateStatus(false, "Not paired — scan QR in Settings")
            }
        }
    }

    fun pairFromQrJson(rawJson: String): Boolean {
        return try {
            val qr = json.decodeFromString(PairingQrPayload.serializer(), rawJson.trim())
            stopDemoLoop()
            interruptTracking()
            val nextSettings = _state.value.settings.copy(demoMode = false)
            prefs.saveSettings(nextSettings)
            _state.update { it.copy(settings = nextSettings, toastMessage = "Pairing with " + qr.host + "…") }
            wss.connectWithPairingQr(qr)
            true
        } catch (e: Exception) {
            _state.update { it.copy(toastMessage = "Invalid QR payload: " + (e.message ?: "parse error")) }
            false
        }
    }

    fun reconnect() {
        val cfg = _state.value.pairing
        if (cfg == null) {
            _state.update { it.copy(toastMessage = "No PC paired yet") }
            return
        }
        stopDemoLoop()
        updateSettings { it.copy(demoMode = false) }
        wss.connect(cfg)
    }

    fun forgetPairing() {
        wss.disconnect()
        prefs.clearPairing()
        _state.update {
            it.copy(
                pairing = null,
                connected = false,
                connectionStatus = "Pairing cleared",
                toastMessage = "Pairing removed"
            )
        }
    }

    fun demoToggleSeat() {
        demo.toggleSeat()
    }

    fun demoSetHealth(hp: Float) {
        demo.setHealth(hp)
    }

    private fun startDemoLoop() {
        stopDemoLoop()
        updateStatus(true, "Demo Mode (Simulated 5.0 Telemetry)")
        addLog("telemetry", "info", "Demo Mode active — tap Controls or Emotes to test.")
        demoJob = viewModelScope.launch {
            while (true) {
                onTelemetry(demo.nextFrame())
                delay(120)
            }
        }
    }

    private fun stopDemoLoop() {
        demoJob?.cancel()
        demoJob = null
    }

    private fun updateStatus(connected: Boolean, status: String) {
        _state.update { it.copy(connected = connected, connectionStatus = status) }
    }

    private fun addLog(source: String, level: String, message: String) {
        val entry = LogEntryPayload(
            timestampMs = System.currentTimeMillis(),
            source = source,
            level = level,
            message = message
        )
        _state.update { st ->
            st.copy(logs = (listOf(entry) + st.logs).take(150))
        }
    }

    override fun onConnectionState(connected: Boolean, status: String) {
        if (_state.value.settings.demoMode) return
        if (!connected) interruptTracking()
        updateStatus(connected, status)
        addLog("telemetry", if (connected) "info" else "warn", status)
    }

    override fun onPaired(config: PairingConfig) {
        prefs.savePairing(config)
        _state.update { it.copy(pairing = config, toastMessage = "Paired with " + config.host) }
        addLog("telemetry", "info", "Paired with PC Companion (" + config.host + ":" + config.port + ")")
    }

    override fun onTelemetry(payload: TelemetryPayload) {
        val cur = _state.value
        val actor = payload.actor
        var nextTab = cur.activeTab

        if (actor != null) {
            when (seatAutoSwitch.onFrame(
                autoSwitch = cur.settings.autoSwitchScreen,
                actorPresent = true,
                stateAvailable = actor.stateAvailable,
                locomotion = actor.locomotion,
                vehiclePresent = payload.vehicle != null,
                seatName = actor.seatName,
                events = payload.events
            )) {
                SeatAutoSwitch.Target.SHIP -> nextTab = MfdTab.SHIP
                SeatAutoSwitch.Target.ON_FOOT -> nextTab = MfdTab.ON_FOOT
                null -> {}
            }
        }

        val thresholds = AlertThresholds(cur.settings.warningHpPct, cur.settings.criticalHpPct)
        val newAlert = if (actor != null) HealthAlertEvaluator.evaluate(actor.healthPct, thresholds) else HealthAlertLevel.NONE
        if (HealthAlertEvaluator.shouldTriggerCue(cur.healthAlert, newAlert)) {
            triggerAlertCue(newAlert)
            val lvl = if (newAlert == HealthAlertLevel.CRITICAL) "crit" else "warn"
            addLog("telemetry", lvl, "HEALTH ALERT: " + actor?.healthPct?.toInt() + "% (" + newAlert.name + ")")
        }

        recordFeatures(payload)

        if (!payload.events.isNullOrEmpty()) {
            payload.events.forEach { ev -> addLog("telemetry", "info", "Event: " + ev) }
        }

        val indicators = shipIndicators.onTelemetry(payload.vehicle)
        _state.update {
            it.copy(
                activeTab = nextTab,
                telemetry = payload,
                healthAlert = newAlert,
                shipIndicators = indicators
            )
        }
    }

    override fun onActions(actions: List<ActionItem>) {
        if (actions.isNotEmpty()) {
            _state.update { it.copy(actions = actions) }
        }
    }

    override fun onActionResult(actionName: String, status: String, message: String) {
        val hint = when {
            status == "MAP_INACTIVE" && actionName.startsWith("emote_") -> "stand on foot to use emotes"
            message.isNotBlank() -> message
            else -> ""
        }
        val text = ActionLabels.formatName(actionName) + ": " + status + (if (hint.isNotBlank()) " — " + hint else "")
        addLog("action", if (status == "OK") "info" else "warn", text)
        val indicators = if (status != "OK") shipIndicators.onActionFailed(actionName) else shipIndicators.onActionSucceeded(actionName)
        _state.update { it.copy(toastMessage = text, shipIndicators = indicators) }
    }

    override fun onLogEntry(entry: LogEntryPayload) {
        _state.update { st -> st.copy(logs = (listOf(entry) + st.logs).take(150)) }
    }

    private fun triggerAlertCue(level: HealthAlertLevel) {
        val s = _state.value.settings
        if (s.hapticsEnabled) {
            val vib = getVibrator()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (level == HealthAlertLevel.CRITICAL) {
                    VibrationEffect.createWaveform(longArrayOf(0, 140, 80, 220), -1)
                } else {
                    VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vib?.vibrate(effect)
            }
        }
    }

    private fun vibrateClick() {
        if (!_state.value.settings.hapticsEnabled) return
        val vib = getVibrator()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib?.vibrate(VibrationEffect.createOneShot(22, 90))
        }
    }

    private fun getVibrator(): Vibrator? {
        val ctx = getApplication<Application>()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (ctx.getSystemService(Application.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Application.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    override fun onCleared() {
        stopDemoLoop()
        if (networkRegistered) {
            runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
            networkRegistered = false
        }
        wss.shutdown()
        synchronized(featureLock) {
            saveJson("sessions.json", SessionHistory.serializer(), realTracker.data)
            synchronized(pendingWrites) {
                featuresClosed = true
                storageExecutor.execute { flushWrites() }
                storageExecutor.shutdown()
            }
        }
        super.onCleared()
    }
}
