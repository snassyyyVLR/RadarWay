package com.radarway.app

import android.app.Application
import com.radarway.app.drive.DriveEngine
import com.radarway.app.media.MediaSessionHub
import org.maplibre.android.MapLibre

/**
 * Application-scoped host of [DriveEngine]: the engine and every service it owns outlive the
 * activity, so background location, alerts, navigation and the foreground service keep running
 * when the activity is destroyed.
 */
class RadarWayApplication : Application() {

    lateinit var engine: DriveEngine
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        engine = DriveEngine(this)
        // Start tracking the phone's media session for the Now Playing banner (no-op until the
        // user grants Notification access).
        try {
            MediaSessionHub.refresh(this)
        } catch (_: Throwable) {
        }
    }
}
