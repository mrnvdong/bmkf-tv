package com.bmkf.tv.data.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import com.bmkf.tv.data.model.RemoteCastCommand
import com.bmkf.tv.data.network.HttpClient
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Persistent lightweight WebSocket bridge to `https://box.nguyendong.cv/tv-remote`.
 * Enables genuine HTTPS Web Speech API (Vietnamese voice) on iPhone Safari & Android Chrome
 * plus D-Pad / Channel / Volume remote buttons with zero LAN HTTP microphone restrictions.
 */
class CloudTvRemoteClient(
    private val roomId: String,
    private val token: String,
    private val deviceName: String = "BMKF TV",
    private val onVoiceCommand: (String) -> Unit,
    private val onRemoteKey: (String) -> Unit,
    private val onCastCommand: (RemoteCastCommand) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()
    private val enabled = AtomicBoolean(false)
    @Volatile
    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var heartbeatJob: Job? = null
    @Volatile
    private var lastNowPlaying: String = "BMKF TV"
    @Volatile
    private var backoffMs: Long = 2_000L

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    val webRemoteUrl: String = "$REMOTE_WEB_BASE?r=${urlEncode(roomId)}&k=${urlEncode(token)}"

    private val wsClient: OkHttpClient by lazy {
        HttpClient.okHttp.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    fun start() {
        if (!enabled.compareAndSet(false, true)) return
        backoffMs = 2_000L
        connectNow()
    }

    fun stop() {
        enabled.set(false)
        val prevSocket: WebSocket?
        synchronized(stateLock) {
            reconnectJob?.cancel()
            reconnectJob = null
            heartbeatJob?.cancel()
            heartbeatJob = null
            prevSocket = socket
            socket = null
        }
        runCatching { prevSocket?.close(1000, "Stopped") }
        _connected.value = false
    }

    fun reconnectIfNeeded() {
        if (!enabled.get() || _connected.value) return
        synchronized(stateLock) {
            reconnectJob?.cancel()
            reconnectJob = null
            backoffMs = 1_500L
        }
        connectNow()
    }

    fun updateNowPlaying(label: String) {
        val clean = label.trim().take(80)
        if (clean.isEmpty()) return
        lastNowPlaying = clean
        val payload = """{"type":"status","nowPlaying":${quoteJson(clean)}}"""
        runCatching { socket?.send(payload) }
    }

    private fun connectNow() {
        if (!enabled.get()) return
        val wsUrl = "$REMOTE_WS_BASE?room=${urlEncode(roomId)}&token=${urlEncode(token)}&name=${urlEncode(deviceName)}"
        val req = Request.Builder().url(wsUrl).build()
        val oldSocket: WebSocket?
        synchronized(stateLock) {
            if (!enabled.get()) return
            oldSocket = socket
            socket = wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (!enabled.get() || socket !== webSocket) {
                        webSocket.close(1000, "Superseded")
                        return
                    }
                    backoffMs = 2_000L
                    _connected.value = true
                    updateNowPlaying(lastNowPlaying)
                    startHeartbeat(webSocket)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (socket !== webSocket) return
                    if (text == "TV_PONG" || text == "PONG") return
                    handleMessage(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onDisconnected(webSocket)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onDisconnected(webSocket)
                }
            })
        }
        runCatching { oldSocket?.cancel() }
    }

    private fun startHeartbeat(ws: WebSocket) {
        synchronized(stateLock) {
            heartbeatJob?.cancel()
            heartbeatJob = scope.launch {
                while (isActive && enabled.get() && socket === ws) {
                    delay(28_000L)
                    if (!runCatching { ws.send("TV_PING") }.getOrDefault(false)) break
                }
            }
        }
    }

    private fun onDisconnected(ws: WebSocket) {
        synchronized(stateLock) {
            if (socket !== ws) return
            socket = null
            _connected.value = false
            heartbeatJob?.cancel()
            heartbeatJob = null
        }
        if (!enabled.get()) return
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        synchronized(stateLock) {
            reconnectJob?.cancel()
            val wait = backoffMs
            backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
            reconnectJob = scope.launch {
                delay(wait)
                if (enabled.get() && !_connected.value) {
                    connectNow()
                }
            }
        }
    }

    internal fun handleMessage(raw: String) {
        val obj = runCatching { HttpClient.json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        parseAndDispatch(obj)
    }

    private fun parseAndDispatch(obj: JsonObject) {
        val type = obj["type"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
        when (type) {
            "voice" -> {
                val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (text.isNotEmpty()) onVoiceCommand(text)
            }
            "key" -> {
                val key = obj["key"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
                if (key.isNotEmpty()) onRemoteKey(key)
            }
            "cast" -> {
                val castType = obj["castType"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
                    ?: obj["kind"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
                val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val source = obj["source"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (castType.isNotEmpty() && (url.isNotEmpty() || id.isNotEmpty())) {
                    onCastCommand(RemoteCastCommand(type = castType, source = source, id = id, title = title, url = url))
                }
            }
        }
    }

    private fun quoteJson(s: String): String {
        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        return "\"$escaped\""
    }

    private fun urlEncode(raw: String): String =
        runCatching { URLEncoder.encode(raw, "UTF-8") }.getOrDefault(raw)

    companion object {
        const val REMOTE_WEB_BASE = "https://box.nguyendong.cv/tv-remote"
        const val REMOTE_WS_BASE = "wss://box.nguyendong.cv/api/tv-remote/ws"
    }
}
