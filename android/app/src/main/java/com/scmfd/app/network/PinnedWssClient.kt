package com.scmfd.app.network

import android.os.Build
import com.scmfd.app.data.ActionItem
import com.scmfd.app.data.LogEntryPayload
import com.scmfd.app.data.PairingConfig
import com.scmfd.app.data.PairingQrPayload
import com.scmfd.app.data.TelemetryPayload
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

interface WssCallbacks {
    fun onConnectionState(connected: Boolean, status: String)
    fun onPaired(config: PairingConfig)
    fun onTelemetry(payload: TelemetryPayload)
    fun onActions(actions: List<ActionItem>)
    fun onActionResult(actionName: String, status: String, message: String)
    fun onLogEntry(entry: LogEntryPayload)
}

object ReconnectPolicy {
    fun delaySeconds(attempt: Int): Long = minOf(30L, 1L shl attempt.coerceIn(0, 5))

    fun isPinFailure(t: Throwable?): Boolean {
        var current = t
        var depth = 0
        while (current != null && depth++ < 10) {
            if (current is CertificateException) return true
            current = current.cause
        }
        return false
    }
}

class PinnedWssClient(private val callbacks: WssCallbacks) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "scmfd-reconnect").apply { isDaemon = true }
    }
    private var client: OkHttpClient? = null
    private var ws: WebSocket? = null
    private var generation = 0L
    private var pairing: PairingConfig? = null
    private var pendingQr: PairingQrPayload? = null
    private var wanted = false
    private var authenticated = false
    private var attempts = 0
    private var timer: ScheduledFuture<*>? = null
    private var offline = false

    fun connectWithPairingQr(qr: PairingQrPayload) = synchronized(lock) {
        stopLocked()
        pendingQr = qr
        wanted = true
        attempts = 0
        openLocked()
    }

    fun connect(cfg: PairingConfig) = synchronized(lock) {
        stopLocked()
        pairing = cfg
        wanted = true
        attempts = 0
        openLocked()
    }

    /** Called when Android reports a different or restored default network. */
    fun onNetworkAvailable() = synchronized(lock) {
        offline = false
        if (!wanted) return@synchronized
        closeSocketLocked()
        attempts = 0
        openLocked()
    }

    fun onNetworkLost() = synchronized(lock) {
        offline = true
        if (!wanted) return@synchronized
        closeSocketLocked()
        callbacks.onConnectionState(false, "Network lost — waiting for Wi-Fi or another network")
    }

    /** Refresh a broken connection when the app returns to the foreground. */
    fun reconnectIfNeeded() = synchronized(lock) {
        if (wanted && !authenticated && ws == null) {
            closeSocketLocked()
            openLocked()
        }
    }

    private fun openLocked() {
        if (!wanted) return
        timer?.cancel(false)
        timer = null
        val cfg = pairing
        val qr = pendingQr
        val host = cfg?.host ?: qr?.host ?: return
        val port = cfg?.port ?: qr?.port ?: return
        val fp = cfg?.fingerprint ?: qr?.fp ?: return
        val gen = ++generation
        authenticated = false

        callbacks.onConnectionState(false, (if (cfg == null) "Pairing with " else "Connecting to ") + host + "…")
        try {
            val pinnedClient = client ?: buildPinnedClient(fp).also { client = it }
            val urlHost = if (host.contains(":") && !host.startsWith("[")) "[" + host + "]" else host
            val req = Request.Builder().url("wss://" + urlHost + ":" + port + "/ws").build()
            ws = pinnedClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) = synchronized(lock) {
                    if (gen != generation || !wanted) {
                        webSocket.cancel()
                        return@synchronized
                    }
                    val msg = buildJsonObject {
                        if (cfg != null) {
                            put("type", "auth")
                            put("deviceId", cfg.deviceId)
                            put("token", cfg.token)
                        } else if (qr != null) {
                            put("type", "pair")
                            put("pairSecret", qr.pair)
                            put("deviceName", Build.MODEL ?: "Android")
                        }
                    }.toString()
                    webSocket.send(msg)
                }

                override fun onMessage(webSocket: WebSocket, text: String) = synchronized(lock) {
                    if (gen == generation && wanted) handleIncoming(text, host, port, fp)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = synchronized(lock) {
                    if (gen == generation && wanted) {
                        webSocket.close(1000, null)
                        failedLocked("Disconnected", false)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = synchronized(lock) {
                    if (gen == generation && wanted)
                        failedLocked(t.message ?: "TLS/Network error", ReconnectPolicy.isPinFailure(t))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = synchronized(lock) {
                    if (gen == generation && wanted) failedLocked("Disconnected", false)
                }
            })
            timer = scheduler.schedule({
                synchronized(lock) {
                    if (gen == generation && wanted && !authenticated)
                        failedLocked("Connection timed out", false)
                }
            }, 10, TimeUnit.SECONDS)
        } catch (e: Exception) {
            failedLocked(e.message ?: "Connection error", false)
        }
    }

    private fun closeSocketLocked() {
        generation++
        timer?.cancel(false)
        timer = null
        authenticated = false
        try { ws?.cancel() } catch (_: Exception) {}
        ws = null
    }

    private fun failedLocked(reason: String, terminal: Boolean) {
        closeSocketLocked()
        if (!wanted) return
        if (terminal || (pairing == null && pendingQr == null)) {
            wanted = false
            callbacks.onConnectionState(false, "Disconnected: " + reason)
            return
        }
        if (pairing == null) {
            // A one-time pairing code should not be replayed automatically.
            wanted = false
            pendingQr = null
            callbacks.onConnectionState(false, "Pairing failed: " + reason)
            return
        }
        val delay = ReconnectPolicy.delaySeconds(attempts)
        attempts = minOf(attempts + 1, 10)
        callbacks.onConnectionState(false, "Disconnected: " + reason + " — retrying in " + delay + " s")
        val gen = generation
        timer = scheduler.schedule({
            synchronized(lock) {
                if (wanted && gen == generation) openLocked()
            }
        }, delay, TimeUnit.SECONDS)
    }

    fun triggerAction(actionName: String, holdMs: Int? = null): Boolean = synchronized(lock) {
        val socket = ws ?: return@synchronized false
        if (!authenticated) return@synchronized false
        val msg = buildJsonObject {
            put("type", "trigger_action")
            put("requestId", UUID.randomUUID().toString().take(8))
            put("actionName", actionName)
            if (holdMs != null && holdMs > 0) put("holdMs", holdMs)
        }.toString()
        socket.send(msg)
    }

    fun disconnect() = synchronized(lock) { stopLocked() }

    fun shutdown() = synchronized(lock) {
        stopLocked()
        scheduler.shutdownNow()
    }

    private fun stopLocked() {
        wanted = false
        closeSocketLocked()
        pairing = null
        pendingQr = null
        client?.connectionPool?.evictAll()
        client?.dispatcher?.executorService?.shutdown()
        client = null
    }

    private fun handleIncoming(text: String, host: String, port: Int, fp: String) {
        try {
            val obj = json.decodeFromString(JsonObject.serializer(), text)
            when (obj["type"]?.jsonPrimitive?.content) {
                "telemetry" -> {
                    if (authenticated) {
                        val payload = json.decodeFromJsonElement(TelemetryPayload.serializer(), obj)
                        callbacks.onTelemetry(payload)
                    }
                }
                "paired" -> {
                    val devId = obj["deviceId"]?.jsonPrimitive?.content ?: return
                    val token = obj["token"]?.jsonPrimitive?.content ?: return
                    val cfg = PairingConfig(host, port, fp, devId, token)
                    pairing = cfg
                    pendingQr = null
                    authenticated = true
                    attempts = 0
                    timer?.cancel(false)
                    callbacks.onPaired(cfg)
                    callbacks.onConnectionState(true, "Paired & Connected (" + host + ")")
                }
                "auth_ok" -> {
                    authenticated = true
                    attempts = 0
                    timer?.cancel(false)
                    callbacks.onConnectionState(true, "Connected (" + host + ")")
                }
                "actions" -> {
                    val arr = obj["actions"]?.jsonArray ?: return
                    val list = arr.map { json.decodeFromJsonElement(ActionItem.serializer(), it) }
                    callbacks.onActions(list)
                }
                "action_result" -> {
                    val name = obj["actionName"]?.jsonPrimitive?.content ?: ""
                    val status = obj["status"]?.jsonPrimitive?.content ?: ""
                    val message = obj["message"]?.jsonPrimitive?.content ?: ""
                    callbacks.onActionResult(name, status, message)
                }
                "log_entry" -> {
                    val entry = json.decodeFromJsonElement(LogEntryPayload.serializer(), obj)
                    callbacks.onLogEntry(entry)
                }
                "error" -> {
                    val code = obj["code"]?.jsonPrimitive?.content
                    val message = obj["message"]?.jsonPrimitive?.content ?: "Unknown error"
                    if (code == "AUTH_FAILED" || code == "PAIR_INVALID" || code == "UNAUTHENTICATED" || !authenticated) {
                        failedLocked("Server error: " + message, true)
                    } else {
                        callbacks.onLogEntry(LogEntryPayload(source = "telemetry", level = "warn", message = "Server error: " + message))
                    }
                }
            }
        } catch (_: Exception) { }
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02X".format(it) }

        fun buildPinnedClient(expectedSha256Hex: String): OkHttpClient {
            val expected = expectedSha256Hex.replace(":", "").trim().uppercase()
            val trustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    if (chain.isEmpty()) throw CertificateException("Empty server certificate chain")
                    val actual = sha256Hex(chain[0].encoded)
                    if (!actual.equals(expected, ignoreCase = true)) {
                        throw CertificateException("Certificate pin mismatch! Expected " + expected.take(12) + " got " + actual.take(12))
                    }
                }
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            return OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .hostnameVerifier(HostnameVerifier { _, _ -> true })
                .pingInterval(15, TimeUnit.SECONDS)
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        }
    }
}
