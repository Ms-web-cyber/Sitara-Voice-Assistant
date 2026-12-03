package com.sitara.assistant.ai

import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * OpenAI Realtime API client over WebSocket — the second provider option.
 * Mic audio is resampled 16kHz → 24kHz (OpenAI expects pcm16 @ 24kHz);
 * playback is 24kHz PCM16, same as Gemini, so AudioEngine is shared.
 *
 * Flow: session.update on open → input_audio_buffer.append (mic) →
 * response.audio.delta (speaker) → response.done = turn complete.
 * Server VAD handles turn-taking automatically.
 */
class OpenAiRealtimeClient(private val config: OpenAiConfig) : VoiceClient {

    data class OpenAiConfig(
        val apiKey: String,
        val model: String = MODEL_REALTIME,
        val voice: String = "alloy",
        val systemPrompt: String = ""
    )

    override var listener: VoiceClient.Listener? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile override var isConnected = false
        private set
    @Volatile private var closedByUser = false
    @Volatile private var setupDone = false
    @Volatile private var responseActive = false

    private var keepAliveRunnable: Runnable? = null

    // Transcript buffers (flushed on response.done)
    private val inputBuffer = StringBuilder()
    private val outputBuffer = StringBuilder()
    private var inputEmitted = false
    private var outputEmitted = false
    private val itemsWithInputDeltas = mutableSetOf<String>()

    override fun connect() {
        closedByUser = false
        setupDone = false
        responseActive = false
        inputBuffer.clear()
        outputBuffer.clear()
        inputEmitted = false
        outputEmitted = false
        itemsWithInputDeltas.clear()

        val url = "$WS_URL?model=" + URLEncoder.encode(config.model, "UTF-8")
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer " + config.apiKey)
        // Beta header only for the gpt-4o realtime line
        if (config.model.startsWith("gpt-4o")) {
            builder.header("OpenAI-Beta", "realtime=v1")
        }
        webSocket = client.newWebSocket(builder.build(), socketListener)
    }

    override fun disconnect() {
        closedByUser = true
        stopKeepalive()
        webSocket?.close(1000, "user disconnect")
        webSocket = null
        isConnected = false
    }

    /** Mic audio in 16kHz → resample to 24kHz → input_audio_buffer.append. */
    override fun sendAudio(pcm: ByteArray) {
        if (!isConnected || closedByUser) return
        val pcm24 = resample16kTo24k(pcm)
        val msg = JSONObject()
            .put("type", "input_audio_buffer.append")
            .put("audio", Base64.encodeToString(pcm24, Base64.NO_WRAP))
        webSocket?.send(msg.toString())
    }

    /** Text → conversation.item.create + response.create. */
    override fun sendText(text: String) {
        if (!isConnected) return
        // Only one response can be active — cancel the running one first
        if (responseActive) {
            webSocket?.send(JSONObject().put("type", "response.cancel").toString())
        }
        val item = JSONObject().apply {
            put("type", "conversation.item.create")
            put("item", JSONObject().apply {
                put("type", "message")
                put("role", "user")
                put("content", JSONArray().put(JSONObject().apply {
                    put("type", "input_text")
                    put("text", text)
                }))
            })
        }
        webSocket?.send(item.toString())
        webSocket?.send(JSONObject().put("type", "response.create").toString())
    }

    /** Barge-in: cancel current response + clear pending mic buffer. */
    override fun interrupt() {
        if (!isConnected) return
        if (responseActive) {
            webSocket?.send(JSONObject().put("type", "response.cancel").toString())
        }
        webSocket?.send(JSONObject().put("type", "input_audio_buffer.clear").toString())
    }

    // ---------------- WebSocket ----------------

    private val socketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            isConnected = true
            sendSessionUpdate()
            mainHandler.post { listener?.onConnected() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                handleMessage(JSONObject(text))
            } catch (e: Exception) {
                mainHandler.post { listener?.onError("parse: ${e.message}") }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            isConnected = false
            stopKeepalive()
            mainHandler.post {
                listener?.onDisconnected(t.message ?: "connection failed")
                if (!closedByUser) scheduleReconnect()
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            isConnected = false
            stopKeepalive()
            mainHandler.post {
                listener?.onDisconnected(reason)
                if (!closedByUser) scheduleReconnect()
            }
        }
    }

    /** session.update — classic schema for gpt-4o line, GA schema for newer models. */
    private fun sendSessionUpdate() {
        val session = JSONObject()
        val modern = !config.model.startsWith("gpt-4o")

        if (modern) {
            session.put("instructions", config.systemPrompt)
            session.put("output_modalities", JSONArray().put("audio"))
            session.put("audio", JSONObject().apply {
                put("input", JSONObject().apply {
                    put("format", JSONObject().put("type", "audio/pcm").put("rate", 24000))
                    put("transcription", JSONObject().put("model", "whisper-1"))
                    put("turn_detection", JSONObject().put("type", "server_vad"))
                })
                put("output", JSONObject().apply {
                    put("format", JSONObject().put("type", "audio/pcm").put("rate", 24000))
                    put("voice", config.voice)
                })
            })
        } else {
            session.put("modalities", JSONArray().put("text").put("audio"))
            session.put("instructions", config.systemPrompt)
            session.put("voice", config.voice)
            session.put("input_audio_format", "pcm16")
            session.put("output_audio_format", "pcm16")
            session.put("input_audio_transcription", JSONObject().put("model", "whisper-1"))
            session.put("turn_detection", JSONObject().put("type", "server_vad"))
        }

        val msg = JSONObject().put("type", "session.update").put("session", session)
        webSocket?.send(msg.toString())
    }

    private fun handleMessage(msg: JSONObject) {
        when (msg.optString("type")) {

            "session.created", "session.updated" -> {
                if (!setupDone) {
                    setupDone = true
                    startKeepalive()
                    mainHandler.post { listener?.onSetupComplete() }
                }
            }

            // Assistant audio (old + GA event names)
            "response.audio.delta", "response.output_audio.delta" -> {
                val data = msg.optString("delta")
                if (data.isNotEmpty()) {
                    val pcm = Base64.decode(data, Base64.DEFAULT)
                    mainHandler.post { listener?.onAudioReceived(pcm) }
                }
            }

            // Assistant transcript (old + GA event names)
            "response.audio_transcript.delta", "response.output_audio_transcript.delta" -> {
                val d = msg.optString("delta")
                if (d.isNotEmpty()) {
                    outputBuffer.append(d)
                    outputEmitted = true
                    mainHandler.post { listener?.onOutputTranscript(d) }
                }
            }

            // User transcript — incremental delta
            "conversation.item.input_audio_transcription.delta" -> {
                val d = msg.optString("delta")
                val itemId = msg.optString("item_id")
                if (d.isNotEmpty()) {
                    inputBuffer.append(d)
                    inputEmitted = true
                    if (itemId.isNotEmpty()) itemsWithInputDeltas.add(itemId)
                    mainHandler.post { listener?.onInputTranscript(d) }
                }
            }

            // User transcript — final (only if no deltas arrived for this item)
            "conversation.item.input_audio_transcription.completed" -> {
                val itemId = msg.optString("item_id")
                val full = msg.optString("transcript")
                if (full.isNotEmpty() && (itemId.isEmpty() || itemId !in itemsWithInputDeltas)) {
                    inputBuffer.append(full)
                    inputEmitted = true
                    mainHandler.post { listener?.onInputTranscript(full) }
                }
                if (itemId.isNotEmpty()) itemsWithInputDeltas.remove(itemId)
            }

            // Response lifecycle
            "response.created" -> responseActive = true
            "response.done", "response.cancelled" -> {
                responseActive = false
                flushTurn()
            }

            "error" -> {
                val err = msg.optJSONObject("error")
                val message = err?.optString("message") ?: msg.optString("error", "OpenAI error")
                mainHandler.post { listener?.onError(message) }
            }

            // pong, input_audio_buffer.*, rate_limits.updated, etc. — ignored
        }
    }

    /** Flush transcript buffers to the UI exactly once per turn. */
    private fun flushTurn() {
        val input = inputBuffer.toString().trim()
        val output = outputBuffer.toString().trim()
        val hadInput = inputEmitted
        val hadOutput = outputEmitted
        inputBuffer.clear()
        outputBuffer.clear()
        inputEmitted = false
        outputEmitted = false
        mainHandler.post {
            // Fallback: emit full text only if no deltas were streamed
            if (!hadInput && input.isNotEmpty()) listener?.onInputTranscript(input)
            if (!hadOutput && output.isNotEmpty()) listener?.onOutputTranscript(output)
            listener?.onTurnComplete()
        }
    }

    // ---------------- Keepalive (client ping every 30s) ----------------

    private fun startKeepalive() {
        stopKeepalive()
        val r = object : Runnable {
            override fun run() {
                if (isConnected && !closedByUser) {
                    webSocket?.send(JSONObject().put("type", "ping").toString())
                }
                mainHandler.postDelayed(this, KEEPALIVE_INTERVAL * 1000L)
            }
        }
        keepAliveRunnable = r
        mainHandler.postDelayed(r, KEEPALIVE_INTERVAL * 1000L)
    }

    private fun stopKeepalive() {
        keepAliveRunnable?.let { mainHandler.removeCallbacks(it) }
        keepAliveRunnable = null
    }

    private fun scheduleReconnect() {
        mainHandler.postDelayed({ if (!closedByUser) connect() }, RECONNECT_DELAY * 1000L)
    }

    // ---------------- 16kHz → 24kHz linear resample ----------------

    private fun resample16kTo24k(input: ByteArray): ByteArray {
        val inSamples = input.size / 2
        if (inSamples == 0) return input
        val outSamples = inSamples * 3 / 2
        val out = ByteArray(outSamples * 2)
        var o = 0
        var i = 0
        while (i < outSamples) {
            val srcExact = i * 2.0 / 3.0      // 16k/24k = 2/3
            val idx = srcExact.toInt()
            val frac = (srcExact - idx).toFloat()
            val s0 = sampleAt(input, idx, inSamples)
            val s1 = sampleAt(input, idx + 1, inSamples)
            val s = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)
            out[o] = (s and 0xFF).toByte()
            out[o + 1] = ((s shr 8) and 0xFF).toByte()
            o += 2
            i++
        }
        return out
    }

    private fun sampleAt(buf: ByteArray, index: Int, count: Int): Int {
        val j = index.coerceIn(0, count - 1)
        val lo = buf[j * 2].toInt() and 0xFF
        val hi = buf[j * 2 + 1].toInt()
        return (hi shl 8) or lo              // signed 16-bit little-endian
    }

    companion object {
        const val WS_URL = "wss://api.openai.com/v1/realtime"

        const val MODEL_REALTIME = "gpt-4o-realtime-preview"
        const val MODEL_REALTIME_MINI = "gpt-4o-realtime-mini"
        const val MODEL_GA = "gpt-realtime"

        const val KEEPALIVE_INTERVAL = 30L    // seconds
        const val RECONNECT_DELAY = 3L        // seconds
    }
}
