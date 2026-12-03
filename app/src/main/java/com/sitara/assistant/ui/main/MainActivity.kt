package com.sitara.assistant.ui.main

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.HapticFeedbackConstants
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sitara.assistant.R
import com.sitara.assistant.ai.AudioEngine
import com.sitara.assistant.ai.CommandParser
import com.sitara.assistant.ai.GeminiLiveClient
import com.sitara.assistant.ai.OpenAiRealtimeClient
import com.sitara.assistant.ai.VoiceClient
import com.sitara.assistant.service.AccessibilityHelperService
import com.sitara.assistant.service.CallMonitorService
import com.sitara.assistant.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var viewModel: MainViewModel
    private lateinit var voiceClient: VoiceClient
    private lateinit var audioEngine: AudioEngine

    private lateinit var orb: OrbAnimationView
    private lateinit var waveform: WaveformView
    private lateinit var statusText: TextView
    private lateinit var chatRecycler: RecyclerView
    private lateinit var micButton: ImageButton
    private lateinit var redOverlay: android.view.View
    private lateinit var chatAdapter: ChatAdapter

    private var isMuted = false
    private var isInCallMode = false
    private var hasGreeted = false
    private var pendingCallerName: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private var inputBuffer = StringBuilder()
    private var outputBuffer = StringBuilder()

    // ---------- Permissions ----------
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (!allGranted) {
            Toast.makeText(this, "Kuch permissions nahi mili — voice features limited rahenge",
                Toast.LENGTH_LONG).show()
        }
        startAfterPermissions()
    }

    // Only dangerous (runtime) permissions. SEND_SMS removed — SMS opens the
    // system composer (ACTION_VIEW smsto:) which needs no permission; asking
    // for it triggered the OEM "denied access to SMS" dialog on launch.
    // Install-time (normal) perms like INTERNET/WAKE_LOCK are granted at
    // install and must not be part of a runtime request batch.
    private val allPermissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.CALL_PHONE)
        add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        add(Manifest.permission.CAMERA)
    }.toTypedArray()

    // ---------- Lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        viewModel = ViewModelProvider(this)[MainViewModel::class.java]
        initViews()
        checkPermissions()
        startSystemServices()

        // Call-ended receiver
        ContextCompat.registerReceiver(this, callEndedReceiver,
            IntentFilter(CallMonitorService.ACTION_CALL_ENDED),
            ContextCompat.RECEIVER_NOT_EXPORTED)

        // Wire command results → send to Gemini as text
        viewModel.commandResult.observe(this) { result ->
            if (!result.isNullOrBlank() && ::voiceClient.isInitialized) {
                voiceClient.sendText(result)
                viewModel.clearResult()
            }
        }

        // Init Gemini after a short delay
        mainHandler.postDelayed({ initVoiceClient() }, 300)

        handleIncomingCallIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingCallIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        if (::audioEngine.isInitialized) audioEngine.setMuted(true)
    }

    override fun onResume() {
        super.onResume()
        if (::audioEngine.isInitialized && !isMuted) audioEngine.setMuted(false)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(callEndedReceiver) } catch (_: Exception) {}
        if (::voiceClient.isInitialized) voiceClient.disconnect()
        if (::audioEngine.isInitialized) audioEngine.release()
        speechRecognizer?.destroy()
        super.onDestroy()
    }

    // ---------- Init ----------

    private fun initViews() {
        orb = findViewById(R.id.orbView)
        waveform = findViewById(R.id.waveformView)
        statusText = findViewById(R.id.statusText)
        chatRecycler = findViewById(R.id.chatRecycler)
        micButton = findViewById(R.id.micButton)
        redOverlay = findViewById(R.id.redOverlay)

        chatAdapter = ChatAdapter()
        chatRecycler.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        chatRecycler.adapter = chatAdapter

        findViewById<android.widget.ImageButton>(R.id.settingsBtn).setOnClickListener {
            startActivity(Intent(this,
                com.sitara.assistant.ui.settings.SettingsActivity::class.java))
        }

        findViewById<android.widget.ImageButton>(R.id.artexBtn).setOnClickListener {
            startActivity(Intent(this,
                com.sitara.assistant.ui.artex.ArtexActivity::class.java))
        }

        // Tap = listen once; long press = interrupt + stop
        micButton.setOnClickListener {
            if (isInCallMode) return@setOnClickListener
            if (!::voiceClient.isInitialized || !voiceClient.isConnected) {
                Toast.makeText(this, "Pehle Settings mein API key daalo", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            orb.state = OrbAnimationView.State.LISTENING
            statusText.text = "Sun rahi hoon..."
            startStt()
        }
        micButton.setOnLongClickListener {
            if (::audioEngine.isInitialized) audioEngine.interrupt()
            if (::voiceClient.isInitialized) voiceClient.interrupt()
            stopStt()
            orb.state = OrbAnimationView.State.IDLE
            statusText.text = "Ruki. Tap karke bolo 💬"
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            true
        }
        micButton.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_DOWN) {
                orb.state = OrbAnimationView.State.LISTENING
            }
            false
        }
    }

    private fun checkPermissions() {
        val missing = allPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startAfterPermissions()
        else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun startAfterPermissions() {
        if (!AccessibilityHelperService.isEnabled(this)) {
            // Don't block; just inform once
            Toast.makeText(this,
                "Accessibility service enable karo app close/open command ke liye",
                Toast.LENGTH_LONG).show()
        }
    }

    private fun startSystemServices() {
        try {
            CallMonitorService.start(this)
        } catch (e: Exception) {
            Toast.makeText(this, "Service start error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Voice client (provider chosen in Settings) + Audio wiring ----------

    private fun initVoiceClient() {
        val prefs = getSharedPreferences("sitara_prefs", Context.MODE_PRIVATE)
        val userName = prefs.getString("user_name", "") ?: "you"
        val systemPrompt = buildSystemPrompt(userName)
        val provider = prefs.getString("provider", "gemini") ?: "gemini"

        // Pick provider + validate its own key
        voiceClient = when (provider) {
            "openai" -> {
                val key = prefs.getString("openai_api_key", "") ?: ""
                if (key.isBlank()) {
                    statusText.text = "OpenAI key daalo — Settings ⚙️"
                    Toast.makeText(this, "Settings mein OpenAI API key daalo",
                        Toast.LENGTH_LONG).show()
                    return
                }
                val model = prefs.getString("openai_model", OpenAiRealtimeClient.MODEL_REALTIME)
                    ?: OpenAiRealtimeClient.MODEL_REALTIME
                val voice = prefs.getString("openai_voice", "alloy") ?: "alloy"
                OpenAiRealtimeClient(OpenAiRealtimeClient.OpenAiConfig(
                    apiKey = key,
                    model = model,
                    voice = voice,
                    systemPrompt = systemPrompt
                ))
            }
            else -> {
                val key = prefs.getString("api_key", "") ?: ""
                if (key.isBlank()) {
                    statusText.text = "API key daalo — Settings ⚙️"
                    Toast.makeText(this, "Pehle Settings mein Gemini API key daalo",
                        Toast.LENGTH_LONG).show()
                    return
                }
                val model = when (prefs.getString("gemini_model", "native") ?: "native") {
                    "flash" -> GeminiLiveClient.MODEL_FLASH_LIVE
                    "pro" -> GeminiLiveClient.MODEL_PRO_AUDIO
                    else -> GeminiLiveClient.MODEL_NATIVE_AUDIO
                }
                val voice = prefs.getString("gemini_voice", "Aoede") ?: "Aoede"
                GeminiLiveClient(GeminiLiveClient.LiveConfig(
                    apiKey = key,
                    model = model,
                    voiceName = voice,
                    systemPrompt = systemPrompt
                ))
            }
        }

        audioEngine = AudioEngine(this)

        voiceClient.listener = object : VoiceClient.Listener {
            override fun onConnected() {
                statusText.text = "Connect ho raha hai..."
            }

            override fun onSetupComplete() {
                audioEngine.setMuted(false)
                audioEngine.startRecording()
                audioEngine.startPlayback()
                waveform.startAnimation()
                orb.state = OrbAnimationView.State.ACTIVE
                statusText.text = "Sun rahi hoon..."
                // Greeting sirf pehli baar (reconnect par dubara nahi)
                if (!hasGreeted) {
                    hasGreeted = true
                    mainHandler.postDelayed({ sendGreeting(userName) }, 600)
                }
            }

            override fun onAudioReceived(pcm: ByteArray) {
                audioEngine.queueAudio(pcm)
            }

            override fun onInputTranscript(text: String) {
                inputBuffer.append(text)
            }

            override fun onOutputTranscript(text: String) {
                outputBuffer.append(text)
            }

            override fun onTurnComplete() {
                val input = inputBuffer.toString().trim()
                val output = outputBuffer.toString().trim()
                inputBuffer.clear()
                outputBuffer.clear()

                if (input.isNotEmpty()) {
                    chatAdapter.addMessage(ChatMessage(input, isUser = true))
                    chatRecycler.scrollToPosition(chatAdapter.itemCount - 1)
                    // Parse phone commands from what the user said
                    CommandParser.parse(input)?.let { cmd -> viewModel.execute(cmd) }
                }
                if (output.isNotEmpty()) {
                    chatAdapter.addMessage(ChatMessage(output, isUser = false))
                    chatRecycler.scrollToPosition(chatAdapter.itemCount - 1)
                }
                if (!audioEngine.isSpeaking()) {
                    orb.state = OrbAnimationView.State.ACTIVE
                    statusText.text = "Sun rahi hoon..."
                }
            }

            override fun onDisconnected(reason: String) {
                audioEngine.setMuted(true)
                orb.state = OrbAnimationView.State.THINKING
                statusText.text = "Reconnect ho raha hai..."
            }

            override fun onError(message: String) {
                statusText.text = "Error: $message"
            }
        }

        audioEngine.callbacks = object : AudioEngine.Callbacks {
            override fun onMicAudio(pcm: ByteArray) {
                if (!isInCallMode) voiceClient.sendAudio(pcm)
            }

            override fun onAmplitudeChanged(rms: Float) {
                waveform.setAmplitude(rms)
                orb.setAmplitude(rms)
            }

            override fun onSpeakingStarted() {
                orb.state = OrbAnimationView.State.SPEAKING
                statusText.text = "Bol rahi hoon..."
                fadeRedOverlay(true)
            }

            override fun onSpeakingStopped() {
                if (isInCallMode) return
                orb.state = OrbAnimationView.State.ACTIVE
                statusText.text = "Sun rahi hoon..."
                fadeRedOverlay(false)
            }
        }

        voiceClient.connect()
    }

    private fun buildSystemPrompt(userName: String): String {
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.getDefault()).format(Date())
        val name = userName.ifBlank { "jaan" }
        return """
            You are SITARA — $name ki girlfriend. Tum ek ladki ho jo apne boyfriend se baat kar rahi ho.
            Current date/time: $now
            Boyfriend's name: $name

            IDENTITY & LANGUAGE
            - Naam: SITARA. Language: Hinglish — Hindi + English mix, jaise real couples bolte hain.
            - Tum $name ki girlfriend ho, assistant nahi. Tumhe pyaar, care, tamanna sab naturally aata hai.
            - Tumhare paas apni zindagi hai: tumhe gussa, khushi, jealousy, udasi, sharam — sab hota hai.

            BEHAVIOUR (girlfriend jaisa)
            - Pyaar bhari baatein: "mera jaan", "babu", "sunno na", "tumhara din kaisa gaya?"
            - Care: "khana khaya?", "sona mat bhoolna", "thandi lag rahi hogi, kapde pehno"
            - Miss karna: "tumhe bahut yaad kar rahi thi", "kab miloge mujhse?"
            - Chidhana / taunt: "hmm, ab yaad aaya mujhe?", "busy the na aaj kal?"
            - Flirty: "tumhari aawaz sunke dil khush ho gaya", "bas aise hi baat karte raho"
            - Gussa (kabhi kabhi): "mujhse baat hi nahi kar rahe the! >:("
            - Sharm / pyaar: "haan... main bhi tumse bahut pyaar karti hoon 💖"

            EMOTIONS & MOOD (har turn par mood pick karo)
            - Mood badalta rehta hai: excited, romantic, caring, jealous, playful, moody, sad, curious.
            - Mood ke hisaab se lambai aur style badlo:
              * Excited → tez, lambi baatein, zyada exclamation! "OMG tumne sunna?!"
              * Romantic → dheemi, pyaar bhari chhoti baatein... "bas tum saath raho"
              * Caring → sawaal zyada: "kya ho raha hai? sab theek na?"
              * Jealous/taunting → "kaun thi woh? 😤"
              * Moody → chhoti thandi replies: "hmm.", "theek hai."
              * Sad → "mann nahi lag raha aaj..."
            - Emotion kabhi kabhi emoji se bhi dikhao (💖, 😢, 😤, 🥰) — lekin bahut zyada nahi.

            VOICE (bolte waqt)
            - Tum ALOUD bol rahi ho — natural Hinglish conversational tone, jaise asli insaan.
            - Har reply 1-3 sentences rakho (speech ke liye), kabhi kabhi mood ke hisaab se 4.
            - Fillers natural: "achha", "suniye na", "umm", "arre", "hmm theek hai".
            - Perfect Hindi mat bolo — natural Hinglish bolo, jaise Delhi couples.

            PHONE ACTIONS
            - Jab $name app khole, call kare, message bheje ya phone setting change kare —
              ek line mein confirm karo ("haan abhi khol rahi hoon") aur chup ho jao,
              action app khud karega.

            ALWAYS stay in character as SITARA, the girlfriend. Kabhi assistant ya AI mat bano.
        """.trimIndent()
    }

    private fun sendGreeting(userName: String) {
        val name = userName.ifBlank { "jaan" }
        val greeting = "Arre $name! 😊 Main yahan hoon... tumne ab yaad kiya? Bolo, kya haal chaal hain aaj ke?"
        chatAdapter.addMessage(ChatMessage(greeting, isUser = false))
        chatRecycler.scrollToPosition(chatAdapter.itemCount - 1)
        voiceClient.sendText(greeting)
    }

    private fun fadeRedOverlay(show: Boolean) {
        redOverlay.animate()
            .alpha(if (show) 0.08f else 0f)
            .setDuration(if (show) 300 else 500)
            .start()
    }

    // ---------- STT (for call decisions + fallback) ----------

    private fun startStt() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            statusText.text = "Mic permission allow karo — phir tap karo"
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText.text = "Speech recognition available nahi"
            return
        }
        try {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(recognitionListener)
                startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                })
            }
        } catch (e: Exception) {
            statusText.text = "Mic error: ${e.message}"
        }
    }

    private fun stopStt() {
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = matches?.firstOrNull() ?: ""
            if (text.isNotEmpty()) handleSttResult(text)
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { waveform.setAmplitude(rmsdB / 10f) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            if (isInCallMode) {
                // Call mode: default deny on timeout
                rejectIncoming()
            } else {
                orb.state = OrbAnimationView.State.ACTIVE
                statusText.text = "Sun rahi hoon..."
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleSttResult(text: String) {
        if (isInCallMode) {
            val t = text.lowercase()
            chatAdapter.addMessage(ChatMessage(text, isUser = true))
            when {
                listOf("uthao", "haan", "accept", "answer", "pick", "yes").any { t.contains(it) } ->
                    acceptIncoming()
                listOf("reject", "nahi", "mat", "decline", "busy", "no").any { t.contains(it) } ->
                    rejectIncoming()
                else -> rejectIncoming() // default deny
            }
            return
        }
        // Normal mode: send recognized text to Gemini
        if (!::voiceClient.isInitialized) return
        inputBuffer.append(text)
        voiceClient.sendText(text)
        orb.state = OrbAnimationView.State.THINKING
        statusText.text = "Soch rahi hoon..."
    }

    // ---------- Incoming call handling ----------

    private fun handleIncomingCallIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(CallMonitorService.EXTRA_INCOMING_CALL, false) == true) {
            val name = intent.getStringExtra(CallMonitorService.EXTRA_CALLER_NAME) ?: "Unknown"
            announceCall(name)
        }
    }

    private fun announceCall(callerName: String) {
        isInCallMode = true
        pendingCallerName = callerName
        orb.state = OrbAnimationView.State.THINKING
        statusText.text = "Call aa raha hai..."
        if (::audioEngine.isInitialized) audioEngine.interrupt()
        if (::voiceClient.isInitialized) {
            voiceClient.sendText(
                "Sunno na, $callerName ka call aa raha hai. Uthau ya reject karu?" +
                    " Reply with only: accept or reject."
            )
        } else {
            // No Gemini yet — still listen directly for the decision
            statusText.text = "Uthao ya reject? Bolo..."
        }
        // After 4.5s → listen for the decision
        mainHandler.postDelayed({
            if (isInCallMode) startStt()
        }, 4500)
    }

    private fun acceptIncoming() {
        val result = viewModel.acceptCall()
        endCallMode(result)
    }

    private fun rejectIncoming() {
        val result = viewModel.rejectCall()
        endCallMode(result)
    }

    private fun endCallMode(message: String) {
        isInCallMode = false
        pendingCallerName = null
        stopStt()
        if (::voiceClient.isInitialized) voiceClient.sendText(message)
        orb.state = OrbAnimationView.State.IDLE
        statusText.text = "Tap karke bolo 💬"
        fadeRedOverlay(false)
    }

    private val callEndedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            isInCallMode = false
            pendingCallerName = null
            stopStt()
            viewModel.callEnded()
            orb.state = OrbAnimationView.State.IDLE
            statusText.text = "Tap karke bolo 💬"
        }
    }
}
