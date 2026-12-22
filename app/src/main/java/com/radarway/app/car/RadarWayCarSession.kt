package com.radarway.app.car

import android.content.Intent
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import com.radarway.app.RadarWayApplication

/**
 * One Car App Library session = one screen stack. The root screen ([RadarWayCarScreen]) is the
 * navigation template driven by the app-scoped `DriveEngine`; it pushes [CarSearchScreen] for
 * destination entry.
 */
class RadarWayCarSession : Session() {

    private fun applicationEngine(): com.radarway.app.drive.DriveEngine? =
        (carContext.applicationContext as? RadarWayApplication)?.engine

    override fun onCreateScreen(intent: Intent): Screen =
        RadarWayCarScreen(carContext, applicationEngine())

    override fun onNewIntent(intent: Intent) {
        // Single-screen session: nothing to route. State is re-read on the next onGetTemplate().
    }
}
