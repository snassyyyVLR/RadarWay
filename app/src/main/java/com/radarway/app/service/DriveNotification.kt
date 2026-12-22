package com.radarway.app.service

import android.content.Context

/** Snapshot of what the persistent notification should show right now. */
data class DriveNotificationContent(
    /** e.g. "Turn left onto Rue X" or "RadarWay — watching for alerts". */
    val title: String = "RadarWay active",
    /** e.g. "in 200 m · 48 km/h" or "8.6 km · ETA 18:46". */
    val text: String = "Watching your route for alerts",
    /** Optional third line, e.g. speed / limit line. */
    val subText: String? = null
)

/**
 * Process-wide state holder for the persistent notification content, so the service and the
 * application-scoped DriveEngine can talk without binding: the engine updates [content]
 * through [DriveService.update] / [update], and the running service re-posts the notification.
 */
object DriveNotification {
    const val CHANNEL_ID = "radarway_drive"
    const val NOTIFICATION_ID = 4201

    @Volatile
    var content: DriveNotificationContent = DriveNotificationContent()

    /** Stores [content] and, when the drive service is running, refreshes its notification. */
    fun update(context: Context, content: DriveNotificationContent) {
        this.content = content
        DriveService.refreshNotification(context)
    }
}
