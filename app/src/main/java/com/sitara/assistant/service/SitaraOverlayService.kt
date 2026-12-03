package com.sitara.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.FrameLayout
import androidx.core.app.NotificationCompat
import com.sitara.assistant.R
import com.sitara.assistant.ui.main.MainActivity
import com.sitara.assistant.ui.main.OrbAnimationView

/**
 * Floating orb overlay (foreground service, TYPE_APPLICATION_OVERLAY).
 * Draggable; tap opens MainActivity; X closes it.
 * Triggered by PowerButtonReceiver (double power press).
 */
class SitaraOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> showOverlay()
            ACTION_HIDE -> hideOverlay()
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (overlayView != null) return
        createChannel()
        // FGS start can throw (Android 14 background-start / type restrictions)
        try {
            startForeground(NOTIF_ID, buildNotification())
        } catch (e: Exception) {
            android.util.Log.e("SITARA", "Overlay FGS start failed: $e")
            stopSelf()
            return
        }

        // TYPE_APPLICATION_OVERLAY requires the "Display over other apps" grant
        if (!android.provider.Settings.canDrawOverlays(this)) {
            android.widget.Toast.makeText(
                this,
                "SITARA: Please allow 'Display over other apps'",
                android.widget.Toast.LENGTH_LONG
            ).show()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_orb, null)

        val density = resources.displayMetrics.density
        val sizePx = (SIZE_DP * density).toInt()
        val params = WindowManager.LayoutParams(
            sizePx, sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            x = 0
            y = 0
        }

        // Drag support
        var lastX = 0; var lastY = 0
        var paramX = 0; var paramY = 0
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX.toInt(); lastY = event.rawY.toInt()
                    paramX = params.x; paramY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = paramX + (event.rawX.toInt() - lastX)
                    params.y = paramY + (event.rawY.toInt() - lastY)
                    windowManager?.updateViewLayout(view, params)
                    true
                }
                else -> false
            }
        }

        // Tap orb → open MainActivity
        val orb = view.findViewById<OrbAnimationView>(R.id.overlayOrb)
        orb.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            hideOverlay()
        }

        // Close X
        view.findViewById<ImageButton>(R.id.overlayClose).setOnClickListener {
            hideOverlay()
        }

        windowManager?.addView(view, params)
        overlayView = view
        isRunning = true
    }

    private fun hideOverlay() {
        overlayView?.let {
            windowManager?.removeView(it)
            overlayView = null
        }
        isRunning = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "SITARA Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sitara_notif)
            .setContentTitle("SITARA Overlay")
            .setContentText("Floating orb active")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        hideOverlay()
        super.onDestroy()
    }

    companion object {
        const val ACTION_SHOW = "com.sitara.SHOW_OVERLAY"
        const val ACTION_HIDE = "com.sitara.HIDE_OVERLAY"
        const val CHANNEL_ID = "sitara_overlay_channel"
        private const val NOTIF_ID = 32
        private const val SIZE_DP = 160

        @Volatile var isRunning: Boolean = false
            private set

        fun show(context: Context) {
            val i = Intent(context, SitaraOverlayService::class.java).setAction(ACTION_SHOW)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(i)
            } else {
                context.startService(i)
            }
        }

        fun hide(context: Context) {
            val i = Intent(context, SitaraOverlayService::class.java).setAction(ACTION_HIDE)
            context.startService(i)
        }
    }
}
