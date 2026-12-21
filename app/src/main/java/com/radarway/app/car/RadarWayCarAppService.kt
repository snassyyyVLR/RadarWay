package com.radarway.app.car

import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/**
 * Android Auto / Android Automotive entry point for the Car App Library.
 *
 * The car host binds this service through the `androidx.car.app.CarAppService` intent action
 * (declared in AndroidManifest.xml). Host validation is intentionally permissive: RadarWay is
 * sideloaded and tested against dev hosts / the Desktop Head Unit rather than a Play-signed host
 * allow-list.
 */
class RadarWayCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = RadarWayCarSession()
}
