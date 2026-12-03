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
import java.util.concurrent.TimeUnit

/**
 * Gemini Live API client over WebSocket (BidiGenerateContent, v1alpha).
 * Mirrors the Python reference: setup message on open, 16kHz PCM mic chunks in,
 * 24kHz PCM audio out, 8s silent keepalive, session renew after 540s,
 * auto-reconnect with 3s delay.
 */
class GeminiLiveClient(private val config: LiveConfig) : VoiceClient {

    data class LiveConfig(
        val apiKey: String,
        val model: String = MODEL_NATIVE_AUDIO,
        val voiceName: String = "Aoede",
        val systemPrompt: String = ""
    )

    override var listener: VoiceClient.Listener? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // WebSocket reads are long-lived
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile override var isConnected = false
        private set
    @Volatile var isSpeaking = false
    @Volatile private var closedByUser = false
    @Volatile private var intentionalReconnect = false

    private var keepAliveRunnable: Runnable? = null
    private var renewRunnable: Runnable? = null

    // Transcript buffers (flushed on turnComplete)
    private val inputBuffer = StringBuilder()
    private val outputBuffer = StringBuilder()
    private var inputEmitted = false
    private var outputEmitted = false

    override fun connect() {
        closedByUser = false
        inputBuffer.clear()
        outputBuffer.clear()
        inputEmitted = false
        outputEmitted = false
        val url = WS_URL + "?key=" + config.apiKey
        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, socketListener)
    }

    override fun disconnect() {
        closedByUser = true
        stopKeepalive()
        stopSessionRenewal()
        webSocket?.close(1000, "user disconnect")
        webSocket = null
        isConnected = false
    }

    /** Send mic audio (16kHz mono PCM16) to Gemini. */
    override fun sendAudio(pcm: ByteArray) {
        if (!isConnected) return
        val msg = JSONObject().apply {
            put("realtime_input", JSONObject().apply {
                put("media_chunks", JSONArray().apply {
                    put(JSONObject().apply {
                        put("mime_type", "audio/pcm;rate=16000")
                        put("data", Base64.encodeToString(pcm, Base64.NO_WRAP))
                    })
                })
            })
        }
        webSocket?.send(msg.toString())
    }

    /** Send a text message (client_content). */
    override fun sendText(text: String) {
        if (!isConnected) return
        val msg = JSONObject().apply {
            put("client_content", JSONObject().apply {
                put("turns", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().apply {
                            put(JSONObject().put("text", text))
                        })
                    })
                })
                put("turn_complete", true)
            })
        }
        webSocket?.send(msg.toString())
    }

    /** Interrupt SITARA mid-speech (barge-in). */
    override fun interrupt() {
        if (!isConnected) return
        val msg = JSONObject().apply {
            put("client_content", JSONObject().apply {
                put("turns", JSONArray())
                put("turn_complete", true)
            })
        }
        webSocket?.send(msg.toString())
        isSpeaking = false
    }

    private val socketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            isConnected = true
            intentionalReconnect = false
            sendSetup()
            mainHandler.post { listener?.onConnected() }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                handleMessage(JSONObject(text))
            } catch (e: Exception) {
                listener?.onError("parse: ${e.message}")
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            isConnected = false
            stopKeepalive()
            stopSessionRenewal()
            mainHandler.post {
                listener?.onDisconnected(t.message ?: "connection failed")
                if (!closedByUser) scheduleReconnect()
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            isConnected = false
            stopKeepalive()
            stopSessionRenewal()
            mainHandler.post {
                listener?.onDisconnected(reason)
                if (!closedByUser && !intentionalReconnect) scheduleReconnect()
            }
        }
    }

    private fun sendSetup() {
        val setup = JSONObject().apply {
            put("setup", JSONObject().apply {
                put("model", config.model)
                put("system_instruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", config.systemPrompt))
                    })
                })
                put("generation_config", JSONObject().apply {
                    put("response_modalities", JSONArray().put("AUDIO"))
                    put("speech_config", JSONObject().apply {
                        put("voice_config", JSONObject().apply {
                            put("prebuilt_voice_config", JSONObject().put("voice_name", config.voiceName))
                        })
                    })
                    put("temperature", 0.9)
                })
                put("output_audio_transcription", JSONObject())
                put("input_audio_transcription", JSONObject())
            })
        }
        webSocket?.send(setup.toString())
    }

    private fun handleMessage(msg: JSONObject) {
        // setupComplete
        if (msg.has("setupComplete")) {
            mainHandler.post { listener?.onSetupComplete() }
            startKeepalive()
            startSessionRenewal()
            return
        }

        val serverContent = msg.optJSONObject("serverContent") ?: return
        var handled = false

        // Inline audio data
        val modelTurn = serverContent.optJSONObject("modelTurn")
        if (modelTurn != null) {
            val parts = modelTurn.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val inline = part.optJSONObject("inlineData") ?: continue
                    val data = inline.optString("data")
                    if (data.isNotEmpty()) {
                        val pcm = Base64.decode(data, Base64.DEFAULT)
                        isSpeaking = true
                        handled = true
                        mainHandler.post { listener?.onAudioReceived(pcm) }
                    }
                }
            }
        }

        // Transcripts (streamed as deltas; flags track whether anything streamed)
        serverContent.optJSONObject("outputTranscription")?.optString("text")?.let { t ->
            if (t.isNotEmpty()) {
                outputBuffer.append(t)
                outputEmitted = true
                handled = true
                mainHandler.post { listener?.onOutputTranscript(t) }
            }
        }
        serverContent.optJSONObject("inputTranscription")?.optString("text")?.let { t ->
            if (t.isNotEmpty()) {
                inputBuffer.append(t)
                inputEmitted = true
                handled = true
                mainHandler.post { listener?.onInputTranscript(t) }
            }
        }

        // Interrupted (server stopped speaking)
        if (serverContent.optBoolean("interrupted")) {
            isSpeaking = false
            handled = true
        }

        // Turn complete → flush only if no deltas were streamed (fallback),
        // otherwise MainActivity already has them from onInput/onOutputTranscript
        if (serverContent.optBoolean("turnComplete")) {
            isSpeaking = false
            val input = if (inputEmitted) "" else inputBuffer.toString().trim()
            val output = if (outputEmitted) "" else outputBuffer.toString().trim()
            inputBuffer.clear()
            outputBuffer.clear()
            inputEmitted = false
            outputEmitted = false
            handled = true
            mainHandler.post {
                if (input.isNotEmpty()) listener?.onInputTranscript(input)
                if (output.isNotEmpty()) listener?.onOutputTranscript(output)
                listener?.onTurnComplete()
            }
        }

        if (!handled) {
            // Some servers send generationComplete / toolCalls — ignore for now
        }
    }

    // ---- Keepalive: silent PCM chunk every 8 seconds ----
    private fun startKeepalive() {
        stopKeepalive()
        val silent = ByteArray(SILENT_CHUNK) // 16kHz * 2 bytes * 0.032s ≈ 1024 zeros
        val r = object : Runnable {
            override fun run() {
                if (isConnected && !isSpeaking) sendAudio(silent)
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

    // ---- Session renewal after 540 seconds (9 minutes) ----
    private fun startSessionRenewal() {
        stopSessionRenewal()
        val r = object : Runnable {
            override fun run() {
                if (closedByUser || !isConnected) return
                intentionalReconnect = true
                webSocket?.close(1000, "session renew")
                webSocket = null
                isConnected = false
                // Reconnect immediately with a fresh session
                mainHandler.postDelayed({ if (!closedByUser) connect() }, 500)
            }
        }
        renewRunnable = r
        mainHandler.postDelayed(r, SESSION_RENEW_AFTER * 1000L)
    }

    private fun stopSessionRenewal() {
        renewRunnable?.let { mainHandler.removeCallbacks(it) }
        renewRunnable = null
    }

    private fun scheduleReconnect() {
        mainHandler.postDelayed({ if (!closedByUser) connect() }, RECONNECT_DELAY * 1000L)
    }

    companion object {
        const val WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent"

        const val MODEL_NATIVE_AUDIO = "models/gemini-2.5-flash-native-audio-preview-12-2025"
        const val MODEL_FLASH_LIVE = "models/gemini-2.0-flash-live-001"
        const val MODEL_PRO_AUDIO = "models/gemini-2.5-flash-preview-native-audio-dialog"

        const val SESSION_RENEW_AFTER = 540L   // seconds
        const val KEEPALIVE_INTERVAL = 8L     // seconds
        const val RECONNECT_DELAY = 3L        // seconds
        const val SILENT_CHUNK = 1024         // bytes
    }
}
