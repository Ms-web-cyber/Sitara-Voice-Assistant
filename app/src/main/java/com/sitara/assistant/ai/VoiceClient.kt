package com.sitara.assistant.ai

/**
 * Shared voice-client contract so MainActivity can talk to whichever
 * provider the user picked in Settings (Gemini Live, OpenAI Realtime, ...).
 * Both clients expose the same listener callbacks and PCM audio flow:
 *   mic (16kHz PCM16) → sendAudio(); speaker (24kHz PCM16) ← onAudioReceived().
 */
interface VoiceClient {

    interface Listener {
        fun onConnected() {}
        fun onSetupComplete() {}
        fun onDisconnected(reason: String) {}
        fun onAudioReceived(pcm: ByteArray) {}
        fun onInputTranscript(text: String) {}
        fun onOutputTranscript(text: String) {}
        fun onTurnComplete() {}
        fun onError(message: String) {}
    }

    var listener: Listener?

    val isConnected: Boolean

    fun connect()
    fun disconnect()

    /** Send mic audio (16kHz mono PCM16). */
    fun sendAudio(pcm: ByteArray)

    /** Send a text message. */
    fun sendText(text: String)

    /** Interrupt the assistant mid-speech (barge-in). */
    fun interrupt()
}
