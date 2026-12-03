package com.sitara.assistant.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Auto-start CallMonitorService after device boot. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            CallMonitorService.start(context)
        }
    }
}
