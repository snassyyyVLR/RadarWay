package com.radarway.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.Geo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Streams the driver position from the platform [LocationManager] and exposes it as a cold-start
 * [StateFlow] the map, the proximity engine and the SABRE broadcaster can all observe.
 *
 * Design notes:
 *  - **Two location backends.** [setFusedEnabled] switches between the Google Play Services fused
 *    provider (GPS + Wi-Fi + sensors, keeps reporting at walking pace — the preferred backend for
 *    walking navigation) and the plain platform [LocationManager]. The fused backend is only
 *    used when Play Services is actually installed and the toggle is on ([AppSettings.useFusedLocation]);
 *    otherwise registration silently falls back to the platform providers, so de-Googled phones
 *    keep working with no error.
 *  - **Provider fallback.** `GPS_PROVIDER` when enabled and permitted; otherwise `NETWORK_PROVIDER`;
 *    on Android 12+ with only approximate permission the network provider is still used.
 *  - **Permission-tolerant.** [start] may be called before the runtime permission is granted: it
 *    simply reports [permissionGranted] = false and does nothing. Call [start] again from the
 *    permission-result callback.
 *  - **Mock mode.** For emulator demos and tests: [pushMock] / [setMock] emit synthetic fixes
 *    without touching the GPS, and enabling mock mode stops any real location updates.
 *  - **No filtering surprises.** A fix with non-finite coordinates is rejected outright. A fix
 *    whose reported accuracy is worse than [MAX_ACCURACY_M] is ignored *while a better fix is
 *    already known*, so the cursor never jumps tens of metres because of a bad cell-tower fix.
 *
 * All public methods are expected to be called from the main thread; callbacks are delivered on the
 * main looper.
 */
class DriverLocationProvider(private val context: Context) {

    companion object {
        /** Reject fixes reporting an accuracy radius worse than this (metres) while a fix exists. */
        const val MAX_ACCURACY_M: Float = 80f

        /** Request interval: one update per second, any displacement. */
        const val UPDATE_INTERVAL_MS: Long = 1_000L

        /** Low-power (stationary) interval: 5 s, balanced-power priority for the fused backend. */
        const val LOW_POWER_INTERVAL_MS: Long = 5_000L

        /** Minimum displacement between updates (metres). */
        const val UPDATE_DISTANCE_M: Float = 0f

        /** Distance moved since the last fix above which the derived bearing is trusted. */
        const val MIN_BEARING_DISTANCE_M: Double = 3.0

        /** [activeProvider] value reported while the Play Services fused provider is in use. */
        const val PROVIDER_FUSED: String = "fused"
    }

    private val appContext: Context = context.applicationContext

    private val locationManager: LocationManager? =
        appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    /** Non-null only when Google Play Services is installed and answers a fused client. */
    private val fusedClient: FusedLocationProviderClient? = createFusedClient()

    /** True while the fused backend is selected (the Settings toggle). Defaults to on. */
    private var fusedEnabled: Boolean = true
    /** True when the engine detected the driver stationary: slower / lighter location updates. */
    private var lowPower: Boolean = false
    private var fusedRegistered: Boolean = false

    /** True when this device can use the Play Services fused provider at all. */
    val fusedAvailable: Boolean get() = fusedClient != null

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (location in result.locations) handlePlatformLocation(location)
        }
    }

    private val _location = MutableStateFlow<DriverLocation?>(null)
    /** Latest accepted driver position, or null before the first fix. */
    val location: StateFlow<DriverLocation?> = _location.asStateFlow()

    private val _permissionGranted = MutableStateFlow(false)
    /** True when the app currently holds a usable location permission (fine, or coarse on API 31+). */
    val permissionGranted: StateFlow<Boolean> = _permissionGranted.asStateFlow()

    private val _mockEnabled = MutableStateFlow(false)
    /** True while synthetic fixes are used instead of the real receiver. */
    val mockEnabled: StateFlow<Boolean> = _mockEnabled.asStateFlow()

    private val _rawFixCount = MutableStateFlow(0)
    /** Number of fixes accepted so far (real or mock), useful for a "searching for GPS" indicator. */
    val rawFixCount: StateFlow<Int> = _rawFixCount.asStateFlow()

    private val _activeProvider = MutableStateFlow<String?>(null)
    /** Name of the provider currently registered for updates, or null when not receiving. */
    val activeProvider: StateFlow<String?> = _activeProvider.asStateFlow()

    private val _finePermission = MutableStateFlow(false)
    /** True when precise location (ACCESS_FINE_LOCATION) is granted — required for GPS movement/heading. */
    val finePermissionGranted: StateFlow<Boolean> = _finePermission.asStateFlow()

    private val _approximateOnly = MutableStateFlow(false)
    /**
     * True when only approximate (coarse) location is allowed: the platform then delivers static
     * cell/Wi-Fi fixes with no speed and no bearing, so the cursor barely moves. The UI must tell
     * the user to turn on "Precise location".
     */
    val approximateOnly: StateFlow<Boolean> = _approximateOnly.asStateFlow()

    private var started: Boolean = false
    private var listening: Boolean = false
    private val registeredProviders = HashSet<String>()
    private var mockLocation: DriverLocation? = null
    private var lastAccepted: DriverLocation? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handlePlatformLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
            // No-op: provider availability is re-checked on each start().
        }

        override fun onProviderEnabled(provider: String) {
            // A provider came back (e.g. GPS re-acquired): re-register if we are running.
            if (started && !mockEnabled.value) registerUpdates()
        }

        override fun onProviderDisabled(provider: String) {
            // If the provider we were using went away, try the fallback provider.
            if (started && !mockEnabled.value && _activeProvider.value == provider) registerUpdates()
        }
    }

    // --- permissions -----------------------------------------------------------------------

    /** True when the fine location permission is currently granted. */
    fun hasPermission(): Boolean = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)

    /** True when any location permission usable for a fix is granted (coarse counts on API 31+). */
    private fun hasUsablePermission(): Boolean {
        if (isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) return true
        return isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun updatePermissionState() {
        val fine = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        val usable = fine || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
        _permissionGranted.value = usable
        _finePermission.value = fine
        _approximateOnly.value = usable && !fine
    }

    // --- lifecycle -------------------------------------------------------------------------

    /**
     * Begin receiving fixes. Idempotent; safe to call before the permission is granted (it returns
     * without registering anything and updates [permissionGranted]). Call again from the
     * permission-result callback.
     */
    fun start() {
        started = true
        updatePermissionState()
        if (!_permissionGranted.value) {
            unregisterUpdates()
            return
        }
        if (mockEnabled.value) {
            unregisterUpdates()
            return
        }
        registerUpdates()
    }

    /** Stop receiving fixes. The last [location] stays available. Idempotent. */
    fun stop() {
        started = false
        unregisterUpdates()
    }

    /** Re-read the permission state without starting (e.g. after the user changed it in Settings). */
    fun refreshPermission() {
        updatePermissionState()
    }

    /**
     * Selects the location backend: true = Google Play Services fused provider (when installed),
     * false = platform [LocationManager] only. Switching re-registers immediately if [start] has
     * been called; on devices without Play Services the fused request is simply ignored and the
     * platform providers stay in use.
     */
    fun setFusedEnabled(enabled: Boolean) {
        if (fusedEnabled == enabled) return
        fusedEnabled = enabled
        if (started && !mockEnabled.value) registerUpdates()
    }

    /**
     * Battery/motion awareness: when the driver is stationary, re-register with a slower interval
     * (5 s) and, for the fused backend, balanced-power priority; back to 1 s / high accuracy as
     * soon as movement resumes.
     */
    fun setLowPowerMode(enabled: Boolean) {
        if (lowPower == enabled) return
        lowPower = enabled
        if (started && !mockEnabled.value) registerUpdates()
    }

    // --- mock ------------------------------------------------------------------------------

    /**
     * Enable or disable mock mode. Enabling stops real location updates; disabling resumes them if
     * [start] has been called and the permission is granted.
     */
    fun setMockEnabled(enabled: Boolean) {
        if (_mockEnabled.value == enabled) return
        _mockEnabled.value = enabled
        if (enabled) {
            unregisterUpdates()
            val mock = mockLocation
            if (mock != null) _location.value = mock
        } else {
            mockLocation = null
            if (started && hasUsablePermission()) registerUpdates()
        }
    }

    /**
     * Set the mock fix used in mock mode. Pass null to clear. When mock mode is active the fix is
     * emitted immediately; otherwise it is stored and emitted when mock mode is enabled.
     */
    fun setMock(loc: DriverLocation?) {
        if (loc != null && !isValid(loc.lat, loc.lon)) return
        mockLocation = loc
        if (_mockEnabled.value) {
            if (loc == null) {
                _location.value = null
            } else {
                deliver(loc)
            }
        }
    }

    /** Force mock mode on and emit [loc] right now. */
    fun pushMock(loc: DriverLocation) {
        if (!isValid(loc.lat, loc.lon)) return
        if (!_mockEnabled.value) {
            _mockEnabled.value = true
            unregisterUpdates()
        }
        mockLocation = loc
        deliver(loc)
    }

    // --- internals -------------------------------------------------------------------------

    private fun isValid(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

    private fun deliver(loc: DriverLocation) {
        lastAccepted = loc
        _location.value = loc
        _rawFixCount.value = _rawFixCount.value + 1
    }

    /** Builds the fused client only when Play Services is installed and usable on this device. */
    private fun createFusedClient(): FusedLocationProviderClient? {
        return try {
            val status = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext)
            if (status != ConnectionResult.SUCCESS) return null
            LocationServices.getFusedLocationProviderClient(appContext)
        } catch (_: Throwable) {
            // Play Services missing / broken (de-Googled ROM, stripped GMS): platform path only.
            null
        }
    }

    /**
     * Registers the fused provider. Returns true when registration succeeded; false lets the
     * caller fall back to the platform [LocationManager].
     */
    private fun registerFused(): Boolean {
        val client = fusedClient ?: return false
        return try {
            val interval = if (lowPower) LOW_POWER_INTERVAL_MS else UPDATE_INTERVAL_MS
            val priority = if (lowPower) {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            } else {
                Priority.PRIORITY_HIGH_ACCURACY
            }
            val request = LocationRequest.Builder(priority, interval)
                .setMinUpdateDistanceMeters(UPDATE_DISTANCE_M)
                .setWaitForAccurateLocation(false)
                .build()
            client.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            fusedRegistered = true
            listening = true
            _activeProvider.value = PROVIDER_FUSED
            true
        } catch (se: SecurityException) {
            _permissionGranted.value = false
            false
        } catch (_: Throwable) {
            // Play Services present but unusable (updating, disabled): use the platform providers.
            fusedRegistered = false
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerUpdates() {
        // Start from scratch so a permission upgrade (approx → precise), a backend switch or a
        // GPS toggle is picked up cleanly.
        unregisterUpdates()
        updatePermissionState()
        if (!hasUsablePermission()) return

        // Preferred backend: Google Play Services fused location (GPS + Wi-Fi + sensors).
        if (fusedEnabled && registerFused()) return

        val lm = locationManager ?: return
        val fine = _finePermission.value

        val candidates = buildList {
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            // If the provider-enabled check is unreliable on this device, fall back to the plain
            // provider names; requestLocationUpdates will throw if the provider does not exist.
            if (isEmpty()) {
                if (fine) add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }
        }

        // Register GPS *and* network: GPS gives movement, speed and bearing; network fills gaps
        // (and is the only option while only approximate location is granted).
        for (provider in candidates) {
            try {
                lm.requestLocationUpdates(
                    provider,
                    if (lowPower) LOW_POWER_INTERVAL_MS else UPDATE_INTERVAL_MS,
                    UPDATE_DISTANCE_M,
                    listener,
                    Looper.getMainLooper()
                )
                registeredProviders += provider
            } catch (se: SecurityException) {
                _permissionGranted.value = false
                continue
            } catch (e: IllegalArgumentException) {
                // Provider unavailable on this device: try the next candidate.
                continue
            } catch (e: Exception) {
                continue
            }
        }
        listening = registeredProviders.isNotEmpty()
        _activeProvider.value = when {
            LocationManager.GPS_PROVIDER in registeredProviders -> LocationManager.GPS_PROVIDER
            registeredProviders.isNotEmpty() -> registeredProviders.first()
            else -> null
        }
    }

    private fun unregisterUpdates() {
        if (fusedRegistered) {
            try {
                fusedClient?.removeLocationUpdates(fusedCallback)
            } catch (_: Throwable) {
            }
            fusedRegistered = false
        }
        val lm = locationManager
        if (lm != null && registeredProviders.isNotEmpty()) {
            try {
                lm.removeUpdates(listener)
            } catch (se: SecurityException) {
                // Permission revoked: nothing to unregister.
            }
            registeredProviders.clear()
        }
        listening = false
        _activeProvider.value = null
    }

    private fun handlePlatformLocation(location: Location) {
        if (mockEnabled.value) return
        val lat = location.latitude
        val lon = location.longitude
        if (!isValid(lat, lon)) return

        val accuracy = if (location.hasAccuracy() && location.accuracy.isFinite()) location.accuracy else null
        val previous = lastAccepted
        if (accuracy != null && accuracy > MAX_ACCURACY_M && previous != null) return

        // Ignore fixes that are older than the last one we accepted (out-of-order delivery).
        if (previous != null && location.time > 0L) {
            val previousTs = previous.timestampMs
            // Only compare when the previous fix came from the same (epoch) clock.
            if (previousTs > 0L && location.time < previousTs - 5_000L) return
        }

        val point = com.radarway.app.core.LatLon(lat, lon)
        val distanceFromPrevious = previous?.let { Geo.distanceMeters(it.latLon, point) } ?: 0.0
        val heading: Double? = when {
            location.hasBearing() && location.bearing.isFinite() -> Geo.normalizeDeg(location.bearing.toDouble())
            previous != null && distanceFromPrevious >= MIN_BEARING_DISTANCE_M ->
                Geo.bearingDeg(previous.latLon, point)
            else -> previous?.headingDeg
        }
        val timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis()
        val reportedSpeed: Float? = if (location.hasSpeed() && location.speed.isFinite()) location.speed else null
        // Some providers (and coarse fixes) report speed 0 even while moving: derive it from the
        // displacement when the fix timestamps allow it.
        val derivedSpeed: Float? = previous?.let {
            val dtSeconds = (timestampMs - it.timestampMs) / 1000.0
            if (dtSeconds in 0.2..20.0) (distanceFromPrevious / dtSeconds).toFloat() else null
        }
        val speed: Float? = when {
            reportedSpeed != null && reportedSpeed > 0f -> reportedSpeed
            derivedSpeed != null && derivedSpeed > 0.5f -> derivedSpeed
            else -> reportedSpeed ?: previous?.speedMps
        }
        val altitude: Double? = if (location.hasAltitude() && location.altitude.isFinite()) location.altitude else previous?.altitudeM

        deliver(
            DriverLocation(
                lat = lat,
                lon = lon,
                headingDeg = heading,
                speedMps = speed,
                altitudeM = altitude,
                accuracyM = accuracy,
                timestampMs = timestampMs
            )
        )
    }
}
