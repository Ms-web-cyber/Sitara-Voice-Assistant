package com.sitara.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.provider.ContactsContract
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sitara.assistant.ui.main.MainActivity

/**
 * Foreground service — detects incoming calls via PhoneStateListener,
 * resolves the caller name from Contacts, and tells MainActivity to
 * announce it. Broadcasts "com.sitara.CALL_ENDED" when the call ends.
 */
class CallMonitorService : Service() {

    private var phoneStateListener: PhoneStateListener? = null
    private var lastNumber: String? = null
    private var powerReceiver: PowerButtonReceiver? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            startForeground(NOTIF_ID, buildNotification())
        } catch (e: Exception) {
            // FGS start failed (missing system prerequisite) — never crash the app process
            android.util.Log.e("SITARA", "CallMonitorService FGS start failed: $e")
            stopSelf()
            return
        }

        // SCREEN_ON/OFF are not delivered to manifest receivers on
        // Android 8+ — register the double-power-press receiver at runtime.
        powerReceiver = PowerButtonReceiver()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(powerReceiver, filter)
        }

        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        @Suppress("DEPRECATION")
        val listener = object : PhoneStateListener() {
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                when (state) {
                    TelephonyManager.CALL_STATE_RINGING -> {
                        lastNumber = phoneNumber
                        val name = resolveCallerName(phoneNumber)
                        val intent = Intent(this@CallMonitorService, MainActivity::class.java).apply {
                            putExtra(EXTRA_INCOMING_CALL, true)
                            putExtra(EXTRA_CALLER_NAME, name)
                            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(intent)
                    }
                    TelephonyManager.CALL_STATE_IDLE -> {
                        if (lastNumber != null) {
                            lastNumber = null
                            sendBroadcast(Intent(ACTION_CALL_ENDED).setPackage(packageName))
                        }
                    }
                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        // call in progress — do nothing
                    }
                }
            }
        }
        // listen() throws SecurityException when READ_PHONE_STATE is denied —
        // never let that kill the service (and the app process) on startup.
        @Suppress("DEPRECATION")
        try {
            tm.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            phoneStateListener = listener
        } catch (e: Exception) {
            android.util.Log.e("SITARA", "phone-state listen failed (READ_PHONE_STATE denied?): $e")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onDestroy() {
        powerReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Exception) {}
        }
        powerReceiver = null
        phoneStateListener?.let {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            @Suppress("DEPRECATION")
            tm.listen(it, PhoneStateListener.LISTEN_NONE)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Match last 7+ digits of the incoming number against contacts. */
    private fun resolveCallerName(number: String?): String {
        if (number.isNullOrBlank()) return "Unknown"
        return try {
            val digits = number.filter { it.isDigit() }
            val suffix = if (digits.length > 7) digits.takeLast(7) else digits
            val cr: ContentResolver = contentResolver
            cr.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val num = cursor.getString(numIdx)?.filter { it.isDigit() } ?: continue
                    if (num.endsWith(suffix)) {
                        return cursor.getString(nameIdx) ?: "Unknown"
                    }
                }
                "Unknown"
            } ?: "Unknown"
        } catch (e: SecurityException) {
            "Unknown"
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "SITARA Call Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.sitara.assistant.R.drawable.ic_sitara_notif)
            .setContentTitle("SITARA")
            .setContentText("Call monitor active")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_CALL_ENDED = "com.sitara.CALL_ENDED"
        const val EXTRA_INCOMING_CALL = "INCOMING_CALL"
        const val EXTRA_CALLER_NAME = "CALLER_NAME"
        const val CHANNEL_ID = "sitara_call_channel"
        private const val NOTIF_ID = 31

        fun start(context: Context) {
            val intent = Intent(context, CallMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
