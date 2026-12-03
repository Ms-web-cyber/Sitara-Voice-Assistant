package com.sitara.assistant.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PCM native audio engine — mirrors the Python sounddevice reference.
 *   MIC:      16000 Hz, Mono, PCM 16-bit  → send to WebSocket
 *   SPEAKER:  24000 Hz, Mono, PCM 16-bit  ← received from WebSocket
 *   CHUNK:    1024 bytes
 *
 * Rules:
 *  - while SITARA is speaking → do NOT send mic audio (echo suppression)
 *  - mute toggle → stop sending mic chunks
 *  - interrupt() clears the playback queue
 */
class AudioEngine(private val context: Context) {

    interface Callbacks {
        fun onMicAudio(pcm: ByteArray)            // 16kHz chunk ready to send
        fun onAmplitudeChanged(rms: Float)        // 0f..1f for waveform
        fun onSpeakingStarted()
        fun onSpeakingStopped()
    }

    var callbacks: Callbacks? = null

    private val recording = AtomicBoolean(false)
    private val playing = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val suppressEcho = AtomicBoolean(false)

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var recordThread: Thread? = null
    private var playThread: Thread? = null

    private val playQueue = LinkedBlockingQueue<ByteArray>()

    @Volatile private var speaking = false

    // ---------------- Recording (16kHz) ----------------

    fun startRecording() {
        if (recording.get()) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_IN, CHANNEL_IN, ENCODING
        )
        val bufSize = maxOf(minBuf, CHUNK_SIZE * 4)
        audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_IN, CHANNEL_IN, ENCODING, bufSize
            )
        } catch (e: SecurityException) {
            callbacks?.let { /* no RECORD_AUDIO */ }
            return
        }
        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) return

        recording.set(true)
        recordThread = Thread({
            val buf = ByteArray(CHUNK_SIZE)
            audioRecord?.startRecording()
            while (recording.get()) {
                val read = audioRecord?.read(buf, 0, buf.size) ?: -1
                if (read > 0) {
                    // Amplitude (RMS) for waveform
                    var sum = 0.0
                    var i = 0
                    while (i + 1 < read) {
                        val s = ((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort()
                        sum += s.toDouble() * s.toDouble()
                        i += 2
                    }
                    val rms = Math.sqrt(sum / (read / 2)).toFloat() / 32768f
                    callbacks?.onAmplitudeChanged(rms.coerceIn(0f, 1f))

                    // Echo suppression: don't send mic while SITARA speaks
                    if (!muted.get() && !suppressEcho.get() && !speaking) {
                        callbacks?.onMicAudio(buf.copyOf(read))
                    }
                }
            }
            audioRecord?.stop()
            audioRecord?.release()
            audioRecord = null
        }, "sitara-record").also { it.start() }
    }

    fun stopRecording() {
        recording.set(false)
        recordThread?.join(500)
        recordThread = null
    }

    // ---------------- Playback (24kHz) ----------------

    fun startPlayback() {
        if (playing.get()) return
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_OUT, CHANNEL_OUT, ENCODING
        )
        val bufSize = maxOf(minBuf, CHUNK_SIZE * 4)
        audioTrack = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE_OUT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(ENCODING)
                .build(),
            bufSize,
            AudioTrack.MODE_STREAM,
            android.media.AudioManager.AUDIO_SESSION_ID_GENERATE
        )
        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) return

        playing.set(true)
        audioTrack?.play()
        playThread = Thread({
            while (playing.get()) {
                val chunk = try {
                    playQueue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    break
                }
                if (chunk != null) {
                    if (!speaking) {
                        speaking = true
                        suppressEcho.set(true)
                        callbacks?.onSpeakingStarted()
                    }
                    audioTrack?.write(chunk, 0, chunk.size)
                } else if (speaking) {
                    // Queue drained → SITARA finished speaking
                    speaking = false
                    suppressEcho.set(false)
                    callbacks?.onSpeakingStopped()
                }
            }
            audioTrack?.stop()
            audioTrack?.release()
            audioTrack = null
        }, "sitara-play").also { it.start() }
    }

    fun stopPlayback() {
        playing.set(false)
        playQueue.clear()
        playThread?.join(500)
        playThread = null
        if (speaking) {
            speaking = false
            suppressEcho.set(false)
            callbacks?.onSpeakingStopped()
        }
    }

    /** Queue received 24kHz PCM audio for playback. */
    fun queueAudio(pcm: ByteArray) {
        if (!playing.get()) return
        playQueue.offer(pcm)
    }

    /** Long-press mic: clear playback queue + report stopped (caller sends interrupt). */
    fun interrupt() {
        playQueue.clear()
        if (speaking) {
            speaking = false
            suppressEcho.set(false)
            callbacks?.onSpeakingStopped()
        }
        audioTrack?.pause()
        audioTrack?.flush()
        audioTrack?.play()
    }

    fun setMuted(m: Boolean) {
        muted.set(m)
    }

    fun isMuted(): Boolean = muted.get()

    fun isSpeaking(): Boolean = speaking

    fun release() {
        stopRecording()
        stopPlayback()
    }

    companion object {
        const val SAMPLE_RATE_IN = 16000
        const val SAMPLE_RATE_OUT = 24000
        const val CHANNEL_IN = AudioFormat.CHANNEL_IN_MONO
        const val CHANNEL_OUT = AudioFormat.CHANNEL_OUT_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val CHUNK_SIZE = 1024
    }
}
