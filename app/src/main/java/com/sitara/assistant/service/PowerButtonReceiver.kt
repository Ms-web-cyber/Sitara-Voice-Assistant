package com.sitara.assistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Double power press detection: two SCREEN_OFF/SCREEN_ON pairs within
 * 600ms → show the SITARA overlay orb.
 */
class PowerButtonReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON -> {
                val now = System.currentTimeMillis()
                if (now - lastPress < WINDOW_MS) {
                    lastPress = 0
                    SitaraOverlayService.show(context)
                } else {
                    lastPress = now
                }
            }
        }
    }

    companion object {
        private const val WINDOW_MS = 600L
        @Volatile private var lastPress = 0L
    }
}
