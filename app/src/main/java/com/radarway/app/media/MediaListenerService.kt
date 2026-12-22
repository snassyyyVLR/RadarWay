package com.radarway.app.media

import android.service.notification.NotificationListenerService

/**
 * Empty notification listener whose only purpose is to put RadarWay in Android's
 * "Notification access" list: holding that access is what lets [MediaSessionHub] read the active
 * media sessions (any music app — YouTube Music, YT Music Morphe, Spotify…) and send transport
 * commands to them. The user enables it once under Settings → Notification access.
 */
class MediaListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            MediaSessionHub.refresh(applicationContext)
        } catch (_: Throwable) {
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
    }
}
