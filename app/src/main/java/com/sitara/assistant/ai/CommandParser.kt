package com.sitara.assistant.ai

import com.sitara.assistant.model.AppCommand

/**
 * Parses transcribed speech (Hinglish + English) into AppCommand.
 * Returns null when no command matched → caller lets Gemini handle it
 * as normal conversation.
 */
object CommandParser {

    fun parse(text: String): AppCommand? {
        if (text.isBlank()) return null
        val t = text.lowercase().trim()

        // ---- Prime contacts ----
        if (containsAny(t, "close friend", "closest friend", "mere close friend", "mera close friend")) {
            if (containsAny(t, "call", "phone", "ring")) return AppCommand(AppCommand.PRIME_CALL, mapOf("index" to "0"))
        }
        if (containsAny(t, "meri jaan", "my love", "my life", "mere jaan")) {
            if (containsAny(t, "call", "phone")) return AppCommand(AppCommand.PRIME_CALL, mapOf("index" to "0"))
            if (containsAny(t, "message", "msg", "text", "bhejo")) return AppCommand(AppCommand.PRIME_MSG, mapOf("index" to "0"))
        }
        // "call my second contact" / "teesre contact ko call karo"
        val primeIdx = primeIndex(t)
        if (primeIdx >= 0 && containsAny(t, "call", "phone", "message", "msg")) {
            val type = if (containsAny(t, "message", "msg", "text")) AppCommand.PRIME_MSG else AppCommand.PRIME_CALL
            return AppCommand(type, mapOf("index" to primeIdx.toString()))
        }

        // ---- Flashlight ----
        if (containsAny(t, "torch", "flashlight", "light on")) {
            return if (containsAny(t, "off", "band", "bund", "close"))
                AppCommand(AppCommand.FLASHLIGHT_OFF)
            else AppCommand(AppCommand.FLASHLIGHT_ON)
        }

        // ---- Volume ----
        if (t.contains("volume")) {
            return if (containsAny(t, "up", "badhao", "badha", "increase", "zyada"))
                AppCommand(AppCommand.VOLUME_UP)
            else if (containsAny(t, "down", "kam", "decrease", "lower"))
                AppCommand(AppCommand.VOLUME_DOWN)
            else null
        }

        // ---- WiFi ----
        if (containsAny(t, "wifi", "wi-fi", "internet")) {
            return if (containsAny(t, "off", "band", "bund", "close"))
                AppCommand(AppCommand.WIFI_OFF)
            else if (containsAny(t, "on", "chalu", "start", "kholo"))
                AppCommand(AppCommand.WIFI_ON)
            else null
        }

        // ---- Bluetooth ----
        if (t.contains("bluetooth")) {
            return if (containsAny(t, "off", "band", "bund", "close"))
                AppCommand(AppCommand.BLUETOOTH_OFF)
            else if (containsAny(t, "on", "chalu", "start", "kholo"))
                AppCommand(AppCommand.BLUETOOTH_ON)
            else null
        }

        // ---- WhatsApp message / call ----
        if (t.contains("whatsapp")) {
            val who = extractAfter(t, listOf("ko", "to", "se")) ?: extractName(t)
            if (containsAny(t, "call", "video call", "baat")) {
                return AppCommand(AppCommand.WHATSAPP_CALL, mapOf("name" to (who ?: "")))
            }
            if (containsAny(t, "message", "msg", "text", "bhejo", "likho")) {
                val body = text.substringAfter("message", "").substringAfter("msg", "")
                    .substringAfter("bhejo", "").trim()
                return AppCommand(AppCommand.WHATSAPP_MSG,
                    mapOf("name" to (who ?: ""), "message" to body))
            }
        }

        // ---- Close app ----
        if (containsAny(t, "band karo", "close", "quit", "exit", "band kar")) {
            val app = appNameFrom(t, listOf("band karo", "close", "quit", "exit", "band kar"))
            if (app != null) return AppCommand(AppCommand.CLOSE_APP, mapOf("app_name" to app))
        }

        // ---- Open app ----
        if (containsAny(t, "kholo", "open", "launch", "chalu karo", "start karo")) {
            val app = appNameFrom(t, listOf("kholo", "open", "launch", "chalu karo", "start karo"))
            if (app != null) return AppCommand(AppCommand.OPEN_APP, mapOf("app_name" to app))
        }

        // ---- SMS ----
        if (containsAny(t, "sms", "text message", "message bhejo")) {
            val who = extractName(t)
            val body = text.substringAfter("bhejo", "").substringAfter("saying", "").trim()
            if (who != null) return AppCommand(AppCommand.SMS, mapOf("name" to who, "message" to body))
        }

        // ---- Call [name] ----
        if (containsAny(t, "call karo", "call kar", "phone karo", "call ")) {
            val who = extractName(t)
            if (who != null && !containsAny(who, "kholo", "close"))
                return AppCommand(AppCommand.CALL, mapOf("name" to who))
        }

        return null
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }

    private fun primeIndex(t: String): Int {
        val words = mapOf(
            "first" to 0, "ek" to 0, "1" to 0,
            "second" to 1, "do" to 1, "2" to 1,
            "third" to 2, "teesra" to 2, "3" to 2,
            "fourth" to 3, "chautha" to 3, "4" to 3
        )
        for ((w, i) in words) {
            if (t.contains("$w contact") || t.contains("$w waala") || t.contains("$w wala")) return i
        }
        return -1
    }

    private fun appNameFrom(t: String, verbs: List<String>): String? {
        for (v in verbs) {
            if (t.contains(v)) {
                val after = t.substringAfter(v).trim()
                val name = after.split(" ").firstOrNull { it.isNotBlank() && it !in STOP_WORDS }
                if (!name.isNullOrBlank()) return name
            }
        }
        return null
    }

    private fun extractName(t: String): String? {
        // Patterns: "X ko call karo", "call X", "message X"
        val koIdx = t.indexOf(" ko ")
        if (koIdx > 0) {
            val before = t.substring(0, koIdx).trim().split(" ").lastOrNull()
            if (!before.isNullOrBlank() && before !in STOP_WORDS) return before
        }
        for (prefix in listOf("call ", "message ", "text ")) {
            if (t.startsWith(prefix)) {
                val name = t.removePrefix(prefix).split(" ").firstOrNull()
                if (!name.isNullOrBlank() && name !in STOP_WORDS) return name
            }
        }
        return null
    }

    private fun extractAfter(t: String, seps: List<String>): String? {
        for (s in seps) {
            if (t.contains(" $s ")) {
                val cand = t.substringAfter(" $s ").trim().split(" ").firstOrNull()
                if (!cand.isNullOrBlank() && cand !in STOP_WORDS) return cand
            }
        }
        return null
    }

    private val STOP_WORDS = setOf(
        "karo", "kholo", "band", "close", "open", "mera", "meri", "mujhe", "please",
        "the", "my", "ko", "se", "me", "mein", "aap", "tum", "app", "kar", "do"
    )
}
