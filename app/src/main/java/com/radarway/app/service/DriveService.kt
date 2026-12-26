package com.radarway.app.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.radarway.app.MainActivity
import com.radarway.app.R
import com.radarway.app.RadarWayApplication

/**
 * Foreground service that keeps location/navigation alive while RadarWay is in the background.
 * Its persistent notification mirrors [DriveNotification.content]; the application-scoped
 * DriveEngine pushes updates through [update] and stops location tracking when the user taps
 * "Stop" in the notification (the service then stops itself).
 */
class DriveService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        isRunning = true
        (application as RadarWayApplication).engine.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            try {
                (application as RadarWayApplication).engine.stopLocation()
            } catch (_: Exception) {
                // A failing stop hook must never prevent the service from stopping.
            }
            stopSelfSafely()
            return START_NOT_STICKY
        }
        val notification = buildNotification(this, DriveNotification.content)
        val type = if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        try {
            // ServiceCompat maps the type to the platform call on API 29+ and ignores it below.
            ServiceCompat.startForeground(this, DriveNotification.NOTIFICATION_ID, notification, type)
        } catch (_: SecurityException) {
            // Missing location / foreground-service permission or start refused: do not crash.
            stopSelfSafely()
            return START_NOT_STICKY
        } catch (_: RuntimeException) {
            // e.g. ForegroundServiceStartNotAllowedException / invalid type on some OEM builds.
            stopSelfSafely()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        try {
            // A scored Driver Score trip still running when the service dies is finalised here.
            (application as RadarWayApplication).engine.onServiceDestroyed()
        } catch (_: Exception) {
            // A failing Driver Score hook must never prevent the service from stopping.
        }
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
            // Ignore: the system may already have removed the foreground state.
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopSelfSafely() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
            // Ignore.
        }
        try {
            NotificationManagerCompat.from(this).cancel(DriveNotification.NOTIFICATION_ID)
        } catch (_: Exception) {
            // Ignore: notification may not exist or posting may be denied.
        }
        stopSelf()
    }

    companion object {
        const val ACTION_STOP = "com.radarway.app.action.STOP_DRIVE_SERVICE"

        @Volatile
        var isRunning: Boolean = false
            private set

        /**
         * Starts (or re-delivers to) the foreground service. Returns false when the platform
         * refuses the start (e.g. background-start restriction) instead of throwing.
         */
        fun start(context: Context): Boolean {
            val appContext = context.applicationContext ?: context
            val intent = Intent(appContext, DriveService::class.java)
            return try {
                if (Build.VERSION.SDK_INT >= 26) {
                    ContextCompat.startForegroundService(appContext, intent)
                } else {
                    appContext.startService(intent)
                }
                true
            } catch (_: IllegalStateException) {
                // Includes ForegroundServiceStartNotAllowedException on API 31+.
                false
            } catch (_: SecurityException) {
                false
            } catch (_: RuntimeException) {
                false
            }
        }

        /** Stops the service (and removes its notification) if it is running. */
        fun stop(context: Context) {
            val appContext = context.applicationContext ?: context
            try {
                appContext.stopService(Intent(appContext, DriveService::class.java))
            } catch (_: Exception) {
                // Nothing to stop.
            }
        }

        /** Stores [content] and, if running, re-posts the notification without alerting. */
        fun update(context: Context, content: DriveNotificationContent) {
            DriveNotification.update(context, content)
        }

        /** Convenience overload: [update] with individual fields. */
        fun updateNotification(
            context: Context,
            title: String,
            text: String,
            subText: String? = null
        ) {
            DriveNotification.update(context, DriveNotificationContent(title, text, subText))
        }

        /** Re-posts the stored content when the service is running; safe to call anytime. */
        internal fun refreshNotification(context: Context) {
            if (!isRunning) return
            val appContext = context.applicationContext ?: context
            val notification = buildNotification(appContext, DriveNotification.content)
            notifySafely(appContext, notification)
        }

        @SuppressLint("MissingPermission")
        private fun notifySafely(context: Context, notification: Notification) {
            val manager = NotificationManagerCompat.from(context)
            try {
                if (!manager.areNotificationsEnabled()) return
                manager.notify(DriveNotification.NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
                // POST_NOTIFICATIONS denied: the foreground service keeps running silently.
            } catch (_: RuntimeException) {
                // Ignore unexpected notification-manager failures.
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                if (nm.getNotificationChannel(DriveNotification.CHANNEL_ID) != null) return
                val channel = NotificationChannel(
                    DriveNotification.CHANNEL_ID,
                    "Driving assistant",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Current guidance and alerts while RadarWay runs in the background"
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                    setSound(null, null)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            } catch (_: Exception) {
                // Channel creation is best effort; the notification builder falls back silently.
            }
        }

        private fun buildNotification(context: Context, content: DriveNotificationContent): Notification {
            ensureChannel(context)

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val contentIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                ),
                flags
            )
            val stopIntent = PendingIntent.getService(
                context,
                1,
                Intent(context, DriveService::class.java).setAction(ACTION_STOP),
                flags
            )

            val builder = NotificationCompat.Builder(context, DriveNotification.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_nav)
                .setContentTitle(content.title.ifBlank { context.getString(R.string.app_name) })
                .setContentText(content.text.ifBlank { com.radarway.app.ui.UiText.t("Watching your route for alerts", "Surveillance des alertes sur votre trajet") })
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setContentIntent(contentIntent)
                .setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    stopIntent
                )
            content.subText?.let { builder.setSubText(it) }
            return builder.build()
        }
    }
}
