package com.example.location

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity

/**
 * Keeps continuous device-location tracking alive while AroGrid-3D is in the
 * background. Foreground-only by design: no ACCESS_BACKGROUND_LOCATION is
 * requested for this first phase. The persistent notification is mandatory on
 * Android 10+ for location foreground services.
 */
class TrackingForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as? Application)?.let { LiveTrackingController.get(it).stop() }
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        // The controller is a process singleton; ensure updates resume if the service restarts.
        (application as? Application)?.let { app ->
            val controller = LiveTrackingController.get(app)
            if (!controller.state.value.isTracking) controller.start()
        }
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "AroGrid Live GPS",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Continuous device GPS tracking for offline route recording"
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TrackingForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("AroGrid Live GPS")
            .setContentText("Recording device location · offline map & route active")
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "STOP", stopIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.example.location.STOP_TRACKING"
        private const val CHANNEL_ID = "arogrid_live_gps"
        private const val NOTIFICATION_ID = 1042
    }
}
