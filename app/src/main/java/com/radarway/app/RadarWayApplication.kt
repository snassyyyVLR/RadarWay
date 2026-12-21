package com.radarway.app

import android.app.Application
import com.radarway.app.drive.DriveEngine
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
    }
}
