<div align="center">

# 🔴 SITARA

**Android AI Voice Assistant — with a full emotional girlfriend persona**

*Kotlin · MVVM · Gemini Live + OpenAI Realtime · Native ARTEX recon suite*

[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.22-7F52FF?logo=kotlin&logoColor=white)](#)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-26-3DDC84?logo=android&logoColor=white)](#)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-34-3DDC84?logo=android&logoColor=white)](#)
[![Build](https://github.com/Ms-web-cyber/Sitara-Voice-Assistant/actions/workflows/build.yml/badge.svg)](https://github.com/Ms-web-cyber/Sitara-Voice-Assistant/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/Ms-web-cyber/Sitara-Voice-Assistant?label=release&color=FF1744)](https://github.com/Ms-web-cyber/Sitara-Voice-Assistant/releases)
[![License](https://img.shields.io/badge/License-MIT-blue)](#)

</div>

---

## ⬇️ Download (APK)

**[Latest Release → `SITARA-v1.0.0-debug.apk`](https://github.com/Ms-web-cyber/Sitara-Voice-Assistant/releases/latest)**

Ya **Actions tab** se latest build artifact (`SITARA-debug-APK`) download karo — har `main` push par automatically naya APK build hota hai.

> Install: APK download karo → "Install unknown apps" allow karo → install → Settings mein API key daalo.

---

## 📖 Overview

**SITARA** ek full-featured Android voice assistant hai jo **tumhari girlfriend** ki tarah baat karti hai — Hinglish mein, emotions ke saath, natural human voice mein. Ye sirf ek chatbot nahi: ye tumhare phone ko voice se control karta hai — apps kholo/band karo, call karo, message bhejo, torch/WiFi toggle karo — aur saath hi ek **built-in ARTEX-style penetration testing recon suite** bhi deta hai.

| | |
|---|---|
| 🎙️ **Voice** | Gemini Live (native audio — human-like voice) ya OpenAI Realtime WebSocket |
| 💖 **Personality** | Full emotional girlfriend — moods, taunt, care, flirty, gussa, pyaar |
| 📱 **Phone control** | Apps, calls, SMS, WhatsApp, volume, torch, WiFi/Bluetooth, prime contacts |
| 🛡️ **ARTEX** | Working recon suite — port scan, HTTP probe, DNS enum, UDP probe |
| 🔐 **Multi-provider** | Gemini aur OpenAI ki **alag-alag API keys** — jo provider choose karo, wahi use ho |

---

## ✨ Features & Functions (detailed)

### 1. 🎤 Voice Conversation

- **Push-to-talk mic FAB** — tap karo aur bolo, long-press karo to interrupt/stop
- **Real-time duplex audio** — mic se 16kHz PCM in, speaker par 24kHz PCM out, echo suppression
- **Live transcripts** — tumhari aur SITARA ki baat chat list mein stream hoti hai
- **Barge-in support** — SITARA bol rahi ho to beech mein bol do, wo ruk jayegi
- **Auto-reconnect** — network drop ho to 3 second mein dobara connect, session renew (Gemini: 540s)
- **Keepalive ping** — connection alive rehta hai (8s Gemini / 30s OpenAI)
- **Greeting** — app start hote hi SITARA khud greeting bolti hai (reconnect par nahi dubara)

### 2. 💖 Girlfriend Personality (Full Emotional System)

SITARA koi generic assistant nahi hai — ye **tumhari girlfriend** hai:

| Emotion | Kaise behave karti hai |
|---|---|
| 💕 **Pyaar** | "mera jaan", "babu", "sunno na", "main bhi tumse pyaar karti hoon 💖" |
| 🤗 **Care** | "khana khaya?", "sona mat bhoolna", "thandi lag rahi hogi, kapde pehno" |
| 😢 **Miss** | "tumhe bahut yaad kar rahi thi", "kab miloge mujhse?" |
| 😤 **Taunt/Jealous** | "hmm, ab yaad aaya mujhe?", "busy the na aaj kal?", "kaun thi woh? 😤" |
| 😏 **Flirty** | "tumhari aawaz sunke dil khush ho gaya" |
| ⛅ **Moody** | kabhi lambi excited baatein, kabhi chhoti thandi replies — "hmm.", "theek hai." |
| 😢 **Sad** | "mann nahi lag raha aaj..." |
| 🎉 **Excited** | "OMG tumne sunna?!" — tez, zyada exclamation |

- **Mood system** — har turn par mood badalta hai (excited / romantic / caring / jealous / playful / moody / sad / curious)
- **Mood ke hisaab se reply style badalta hai** — lambai, speed, emoji, fillers
- **Natural Hinglish** — Delhi couples jaisa: "achha", "suniye na", "umm", "arre"
- **Voice human-like** — Gemini *native audio* models se asli insaan jaisi aawaz (emotions voice mein)
- **Sirf GF mode** — Professional / Assistant modes delete kar diye gaye hain

### 3. 📱 Phone Actions (Voice Commands)

| Command (Hinglish/English) | Action |
|---|---|
| "YouTube kholo" / "open YouTube" | App launch |
| "WhatsApp band karo" / "close WhatsApp" | App close (Accessibility se) |
| "Priya ko call karo" / "call Priya" | Contact se call |
| "meri jaan ko msg karo" | Prime contact ko SMS |
| "Deepu ko WhatsApp message bhejo" | WhatsApp message |
| "volume badhao / kam karo" | Media volume |
| "torch on / off" | Camera flashlight |
| "WiFi on / off", "Bluetooth on / off" | Toggles |
| "brightness badhao" | Screen brightness |
| **Incoming call** → "uthao" / "reject" | SITARA call announce karti hai, bolo aur wo pick/reject karti hai |

- **Prime Contacts** — Settings mein save karo (jaise "meri jaan" → number), phir bolo "meri jaan ko call karo"
- **CommandParser** — Hinglish + English dono samajhta hai, natural phrasing ke saath
- **Accessibility service** — app open/close aur UI click ke liye

### 4. 🛡️ ARTEX Recon Suite (built-in, working)

Main screen par **shield button** → ARTEX screen. Ye **asli working network tools** hain jo phone par chalte hain (koi server nahi chahiye):

| Tool | Kya karta hai |
|---|---|
| 🔍 **Host Discovery** | DNS resolve, RTT latency, live common ports (80/443/22) |
| ⚡ **TCP Port Scan** | 24 common ports, har open port ka service name (SSH, MySQL, Redis, RDP...), risk severity |
| 🌐 **HTTP Probe** | Status code, Server header, page title, **security headers audit** — missing HSTS / CSP / X-Frame-Options, tech stack disclosure (X-Powered-By) |
| 🧬 **DNS Enum** | A record, PTR reverse lookup, 12 subdomain brute-force (admin/dev/staging mil jaye to MEDIUM alert) |
| 📡 **UDP Probe** | DNS(53), DHCP(67), NTP(123), SNMP(161), IKE(500), SSDP(1900), mDNS(5353) reply check |

**Findings system (ARTEX jaisa):**
- Har finding **target ke saath bound** hoti hai (jaise ARTEX evidence ko asset se bandhta hai)
- **Severity badges**: `INFO` `LOW` `MEDIUM` `HIGH` `CRITICAL` — color coded
- **Raw evidence** har finding ke saath (jaise `TCP connect host:443 → OPEN (HTTPS)`)
- Progress bar + live scan progress
- Full recon button: discovery → port scan → DNS → HTTP ek saath

### 5. 🔐 Multi-Provider API Keys

- **Settings ⚙️ → Provider spinner**: `Gemini Live (Google)` ya `OpenAI Realtime`
- **Alag-alag key fields**: Gemini key (`AIza...`) aur OpenAI key (`sk-...`) separately save hoti hain
- **Jo provider selected hai, usi ki key validate aur use hoti hai** — OpenAI choose kiya to Gemini key blank ho to bhi chalega
- Provider-specific **model** aur **voice** spinners bhi

| Provider | Models | Voices |
|---|---|---|
| **Gemini Live** | Native Audio (default), Flash Live, Pro Audio Dialog | Aoede, Charon, Kore, Fenrir, Puck, Leda, Orus, Zephyr |
| **OpenAI Realtime** | gpt-4o-realtime-preview, gpt-4o-realtime-mini, gpt-realtime | alloy, echo, shimmer, coral, sage, verse |

- OpenAI client: WebSocket Realtime API, server VAD, session.update (classic + GA schemas), **16kHz→24kHz linear resample** on the fly, keepalive, 3s auto-reconnect, barge-in (response.cancel)

### 6. ⚙️ Settings Screen

- Provider picker + Gemini key + OpenAI key (masked password fields)
- OpenAI model + voice spinners
- Gemini model + voice spinners
- **User name** — SITARA tumhe us naam se bulayegi
- **Prime contacts** — add/delete, voice se call/SMS ke liye
- **Accessibility status** — live enabled/off indicator (tap to open system settings)
- Save → "Restart app to apply"

### 7. 🔧 Background Services

| Service | Kaam |
|---|---|
| **CallMonitorService** | Incoming call detect → SITARA announce → voice decision (uthao/reject) |
| **AccessibilityHelperService** | App open/close, UI click, text type |
| **SitaraOverlayService** | Floating orb overlay (overlay permission) |
| **PowerButtonReceiver** | Power button double-press se assistant wake |
| **BootReceiver** | Phone reboot pe auto-start |

---

## 🎨 UI Screens

### Main Screen (redesigned — professional dark theme)
```
┌──────────────────────────────────────┐
│ 🛡 SITARA              [🛡] [⚙️]     │  ← logo bar + ARTEX + Settings
│    AI COMPANION                      │
│                                      │
│           ╭─────────────╮            │
│           │  ✦ ORB ✦    │            │  ← 7-layer animated Canvas orb
│           ╰─────────────╯            │     (IDLE/LISTENING/SPEAKING/
│           ▁▃▅▇▅▃▁ waveform           │      THINKING/ACTIVE states,
│        "Sun rahi hoon..."            │      mic amplitude se react)
│                                      │
│  ┌────────────────────────────┐      │
│  │ chat — live transcripts    │      │  ← user (red) / SITARA bubbles
│  └────────────────────────────┘      │
│              ( 🎤 )                  │  ← gradient mic FAB
│        Long press to stop            │
└──────────────────────────────────────┘
   background: radial red/purple glow
   red overlay fades in when SITARA speaks
```

- **OrbAnimationView** — 7-layer Canvas orb: glow, rings, particles, pulse — state ke hisaab se color aur animation badalta hai
- **WaveformView** — live mic amplitude bars
- **Chat bubbles** — red-tinted user bubbles, dark SITARA bubbles
- Time / RAM / battery stats **hataye gaye** — clean look

### ARTEX Screen
```
┌──────────────────────────────────────┐
│ [←] 🛡 ARTEX               3 findings│
│  recon & findings                    │
│  ┌─────────────────────┐ ┌──────┐   │
│  │ target.com           │ │ SCAN │   │
│  └─────────────────────┘ └──────┘   │
│  ▓▓▓▓▓░░░░ port-scan: 14/24         │  ← progress
│  (PORT SCAN)(HTTP PROBE)(DNS ENUM)  │  ← tool chips
│  (UDP PROBE)(CLEAR)                 │
│  ┌──────────────────────────────┐   │
│  │ [MEDIUM] port-scan           │   │
│  │ tcp/3306 OPEN — MySQL        │   │  ← severity badge +
│  │ evidence: TCP connect → OPEN │   │     target-bound evidence
│  └──────────────────────────────┘   │
└──────────────────────────────────────┘
```

### Settings Screen
Provider → Keys → Models/Voice → Name → Prime Contacts → Accessibility — sab scrollable dark form.

---

## 📂 Project Structure

```
Sitara/
├── app/src/main/java/com/sitara/assistant/
│   ├── ai/
│   │   ├── VoiceClient.kt            # Shared provider interface + Listener
│   │   ├── GeminiLiveClient.kt       # Gemini v1alpha BidiGenerateContent WS
│   │   ├── OpenAiRealtimeClient.kt   # OpenAI Realtime WS (resample, VAD)
│   │   ├── AudioEngine.kt            # AudioRecord 16k + AudioTrack 24k
│   │   └── CommandParser.kt          # Hinglish/English → AppCommand
│   ├── artex/
│   │   └── ArtexEngine.kt            # Recon: discovery, port scan, HTTP, DNS, UDP
│   ├── model/
│   │   └── AppCommand.kt             # Command data model
│   ├── service/
│   │   ├── AccessibilityHelperService.kt
│   │   ├── CallMonitorService.kt
│   │   ├── SitaraOverlayService.kt
│   │   ├── PowerButtonReceiver.kt
│   │   └── BootReceiver.kt
│   ├── ui/
│   │   ├── main/
│   │   │   ├── MainActivity.kt       # Orchestration + GF system prompt
│   │   │   ├── OrbAnimationView.kt   # 7-layer animated orb
│   │   │   └── UiComponents.kt       # WaveformView + ChatAdapter
│   │   ├── artex/
│   │   │   └── ArtexActivity.kt      # ARTEX recon screen + FindingAdapter
│   │   └── settings/
│   │       └── SettingsActivity.kt   # Provider/keys/models/contacts
│   └── viewmodel/
│       └── MainViewModel.kt          # MVVM: phone actions, calls, contacts
├── app/src/main/res/
│   ├── layout/       (9 layouts — main, settings, artex, chat items...)
│   ├── drawable/     (21 — gradients, pills, chat bubbles, icons)
│   ├── values/       (colors, strings, themes)
│   └── xml/          (accessibility + network security config)
├── app/build.gradle
└── README.md
```

**Tech:** Kotlin 1.9.22 · AGP 8.3.2 · Gradle 8.4 · MVVM · OkHttp WebSocket · minSdk 26 / targetSdk 34

---

## 🚀 Build

### Option 1 — Ready APK (sabse aasan)
**[Releases](https://github.com/Ms-web-cyber/Sitara-Voice-Assistant/releases/latest)** se APK download karo aur install karo. Har `main` push par **GitHub Actions** automatically naya APK build karta hai ([workflow](.github/workflows/build.yml)) — Actions tab se artifact bhi milega.

### Option 2 — Apne se build (Android Studio)
1. Is folder ko **Android Studio** (Hedgehog+) mein kholo
2. Gradle sync hone do (wrapper: Gradle 8.4, AGP 8.3.2, Kotlin 1.9.22)
3. Android 8.0+ (API 26) device par run karo
4. Ya CLI se: `./gradlew assembleDebug` (wrapper missing ho to pehle `gradle wrapper`)

**CI/CD:** `.github/workflows/build.yml` — JDK 17 + Gradle 8.4 se `assembleDebug` → APK artifact upload. Koi bhi push par build hota hai, aur failures Actions mein dikh jaate hain.

---

## 🛠 First-Run Setup

1. **Settings ⚙️** → **Provider** choose karo:
   - **Gemini Live (Google)** → Gemini API key daalo ([Google AI Studio](https://aistudio.google.com/apikey)), model/voice select karo
   - **OpenAI Realtime** → OpenAI key daalo ([platform.openai.com](https://platform.openai.com)), realtime model + voice select karo
   - Dono keys alag-alag fields mein save hoti hain — **jo provider selected hai, usi ki key use hoti hai**
   - **Apna naam** set karo (SITARA usse bulayegi)
2. **Accessibility service** enable karo (app open/close command ke liye)
3. **Microphone, contacts, phone** permissions grant karo
4. Mic par tap karo aur baat karo — ya bolo *"YouTube kholo"*, *"meri jaan ko call karo"*, *"torch on"*
5. **ARTEX 🛡 button** → target daalo (domain/IP) → **SCAN** — findings evidence ke saath

---

## 📋 Permissions (kyun chahiye)

| Permission | Kaam |
|---|---|
| `RECORD_AUDIO` | Voice input |
| `INTERNET` | WebSocket + ARTEX recon |
| `READ_CONTACTS` | Contact naam se call/SMS |
| `CALL_PHONE` / `ANSWER_PHONE_CALLS` | Call + incoming call pick/reject |
| `SEND_SMS` | Voice se SMS |
| `CAMERA` (flashlight) | Torch toggle |
| `SYSTEM_ALERT_WINDOW` | Floating orb overlay |
| Accessibility | App open/close, UI automation |

---

## 🔒 Privacy Notes

- API keys phone ke local `SharedPreferences` mein save hoti hain (Settings mein password-masked fields)
- Audio aur text **seedha provider (Google/OpenAI) ko** jaata hai — koi beech ka server nahi
- ARTEX tools sirf **tumhare diye hue target** par chalte hain — apne hi networks/devices par authorized testing ke liye

---

## 🗺 Roadmap (optional layers)

- [ ] **GBrain memory (v1.1)** — long-term memory (server bridge chahiye)
- [ ] **Hermes execution (v1.2)** — advanced task execution (server bridge chahiye)
- [ ] **Keystore-encrypted API keys**
- [ ] ARTEX server client screen (agar PC par ARTEX hosted ho)

---

## 📄 License

MIT — see [LICENSE](LICENSE).

---

<div align="center">

**SITARA** — *built with ❤️, Kotlin, and a lot of Hinglish*

</div>
