package com.radarway.app.sabre

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.radarway.app.core.AlertType
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.SabreProtocol
import com.radarway.app.core.dedupeKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** A SABRE plugin installed on the device (discovered through the handshake intent filter). */
data class InstalledPlugin(
    val packageName: String,
    val label: String,
    val versionName: String?
)

/** Source of installed SABRE plugins; Android [android.content.pm.PackageManager] in production. */
interface PluginInventory {
    fun installedSabrePlugins(): List<InstalledPlugin>
}

/**
 * Queries broadcast receivers listening for a SABRE handshake action and keeps only packages
 * under `app.sabre.`.
 *
 * Discovery is two-pronged because plugins do not agree on the handshake action:
 *  - the spec action `app.sabre.HANDSHAKE` (found via a broadcast-receiver query);
 *  - per-plugin actions `app.sabre.<plugin>.HANDSHAKE`: WzSabre 2.3's manifest only declares
 *    `app.sabre.wzsabre.{HANDSHAKE,REQUEST,REPORT,CONFIRM,DISCARD,SHUTDOWN}`, so the generic
 *    query alone finds nothing. Known plugin packages are probed with their prefixed action.
 *
 * On Android 11+ this needs the `<queries>` entries declared in AndroidManifest.xml (the generic
 * action intent, the `app.sabre.wzsabre.HANDSHAKE` intent, and the `app.sabre.wzsabre` package).
 */
class AndroidPluginInventory(private val context: Context) : PluginInventory {

    override fun installedSabrePlugins(): List<InstalledPlugin> {
        val pm = try {
            context.packageManager
        } catch (e: Exception) {
            return emptyList()
        }
        val own = try {
            context.packageName
        } catch (e: Exception) {
            null
        }
        val packages = LinkedHashSet<String>()

        // 1. Receivers advertising the generic SABRE handshake action.
        packages += queryPackages(pm, SabreProtocol.HANDSHAKE_ACTION, restrictTo = null, own = own)
        // 2. Known plugin packages probed with their prefixed action (WzSabre / SABRE Plus).
        for (pkg in KNOWN_PLUGIN_PACKAGES) {
            packages += queryPackages(pm, "$pkg.HANDSHAKE", restrictTo = pkg, own = own)
        }
        // 3. Every package found so far is probed once more with its prefixed action, in case it
        //    was found through the generic action but only really answers to the prefixed one.
        for (pkg in packages.toList()) {
            queryPackages(pm, "$pkg.HANDSHAKE", restrictTo = pkg, own = own)
        }

        val out = ArrayList<InstalledPlugin>()
        for (pkg in packages) {
            if (!pkg.startsWith(SabreProtocol.PLUGIN_PACKAGE_PREFIX)) continue
            if (own != null && pkg == own) continue
            val label = try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            } catch (e: Exception) {
                pkg
            }
            val versionName = try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0).versionName
            } catch (e: Exception) {
                null
            }
            out += InstalledPlugin(packageName = pkg, label = label, versionName = versionName)
        }
        return out.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
    }

    private fun queryPackages(
        pm: PackageManager,
        action: String,
        restrictTo: String?,
        own: String?
    ): List<String> {
        return try {
            val intent = Intent(action)
            if (restrictTo != null) intent.setPackage(restrictTo)
            @Suppress("DEPRECATION")
            val infos = pm.queryBroadcastReceivers(intent, 0)
            infos.mapNotNull { info -> info.activityInfo?.packageName }
                .filter { pkg -> pkg.startsWith(SabreProtocol.PLUGIN_PACKAGE_PREFIX) && pkg != own }
        } catch (e: Exception) {
            emptyList()
        }
    }

    companion object {
        /** Packages that ship a SABRE plugin under the protocol's fixed prefix. */
        val KNOWN_PLUGIN_PACKAGES: List<String> = listOf("app.sabre.wzsabre")
    }
}

/**
 * Starts a sleeping SABRE plugin before a retry. WzSabre/SABRE Plus answer handshakes only once
 * their foreground service is up, and a plain broadcast does not bring it up reliably on modern
 * Android. [AndroidPluginLauncher] tries, in order:
 *  1. the plugin's alternative startup activity (`<pkg>.AltStartupActivity` with the
 *     `callback_app` / `callback_component` extras, SABRE v1.1 §3.5);
 *  2. the plugin's launcher activity (`MainActivity`), which starts its foreground service.
 */
interface PluginLauncher {
    /** Returns true when an activity launch was handed to the system. */
    fun launch(packageName: String): Boolean
}

/** Android implementation of [PluginLauncher]; see the interface for the order of attempts. */
class AndroidPluginLauncher(private val context: Context) : PluginLauncher {

    override fun launch(packageName: String): Boolean {
        val pm = try {
            context.packageManager
        } catch (e: Exception) {
            return false
        }
        // 1. Alternative startup activity with the host callback extras.
        try {
            val callback = hostCallbackComponent(pm)
            val intent = Intent().apply {
                component = ComponentName(packageName, "$packageName.AltStartupActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                if (callback != null) {
                    putExtra("callback_app", context.packageName)
                    putExtra("callback_component", callback)
                }
            }
            context.startActivity(intent)
            return true
        } catch (t: Throwable) {
            // No alt-startup activity, not exported, or blocked by the ROM: fall through.
        }
        // 2. The plugin's own launcher activity.
        try {
            val launchIntent = pm.getLaunchIntentForPackage(packageName) ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            return true
        } catch (t: Throwable) {
            return false
        }
    }

    private fun hostCallbackComponent(pm: PackageManager): String? {
        return try {
            pm.getLaunchIntentForPackage(context.packageName)?.component?.flattenToString()
        } catch (e: Exception) {
            null
        }
    }
}

/** Connection lifecycle of [SabreHost]. */
sealed interface SabreStatus {
    data object Idle : SabreStatus
    data class Handshaking(val pluginPackage: String?) : SabreStatus
    data class Ready(val plugin: PluginInfo) : SabreStatus
    data class Error(val message: String) : SabreStatus
}

/**
 * SABRE host: handshake, alert fetch, report/confirm/discard, shutdown.
 *
 * Threading: [connect] and [fetchAlerts] are suspending and never throw for protocol failures
 * (malformed JSON, timeouts, missing plugin); they run their wait on [ioDispatcher] inside
 * [scope], which owns in-flight requests (cancel it to abandon them; the reply receiver is
 * unregistered either way). [report], [confirm], [discard], [shutdown] and [disconnect] are
 * non-suspending and only call `sendBroadcast` through the transport.
 */
class SabreHost(
    private val transport: SabreTransport,
    private val inventory: PluginInventory,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val handshakeTimeoutMs: Long = SabreProtocol.HANDSHAKE_TIMEOUT_MS,
    private val batchTimeoutMs: Long = SabreProtocol.BATCH_TIMEOUT_MS,
    private val overallTimeoutMs: Long = OVERALL_TIMEOUT_MS,
    /** Starts a sleeping plugin when the first handshake gets no reply; null disables it. */
    private val launcher: PluginLauncher? = null,
    /** This app's package name, sent as the non-standard `host_package` handshake field. */
    private val hostPackage: String? = null,
    /** This app's display name, sent as the non-standard `host_name` handshake field. */
    private val hostName: String? = null,
    private val autoStartPlugin: Boolean = true
) {
    private val _plugins = MutableStateFlow<List<InstalledPlugin>>(emptyList())
    val plugins: StateFlow<List<InstalledPlugin>> = _plugins.asStateFlow()

    private val _active = MutableStateFlow<PluginInfo?>(null)
    val active: StateFlow<PluginInfo?> = _active.asStateFlow()

    private val _status = MutableStateFlow<SabreStatus>(SabreStatus.Idle)
    val status: StateFlow<SabreStatus> = _status.asStateFlow()

    /** Last fetch failure message, cleared by a successful fetch or handshake. */
    private val _lastFetchError = MutableStateFlow<String?>(null)
    val lastFetchError: StateFlow<String?> = _lastFetchError.asStateFlow()

    private val connectMutex = Mutex()

    // -----------------------------------------------------------------------------------------
    // Discovery
    // -----------------------------------------------------------------------------------------

    suspend fun refreshPlugins(): List<InstalledPlugin> {
        val list = try {
            withContext(ioDispatcher) { inventory.installedSabrePlugins() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return _plugins.value
        }
        _plugins.value = list
        return list
    }

    // -----------------------------------------------------------------------------------------
    // Handshake
    // -----------------------------------------------------------------------------------------

    /**
     * Handshakes with [packageName]. Returns the validated [PluginInfo] on success; on failure
     * the active plugin is cleared, [status] becomes [SabreStatus.Error] and `null` is returned.
     * A previously active plugin is shut down first.
     *
     * Handshake strategy (WzSabre 2.3 only declares the prefixed action, older proxies only the
     * generic one):
     *  1. `app.sabre.<plugin>.HANDSHAKE`, with `host_package`/`host_name` in the JSON body and a
     *     `response_action` intent extra;
     *  2. on timeout / send failure: start the plugin through [launcher], wait for its foreground
     *     service, then retry the prefixed action;
     *  3. still no answer: try the generic `app.sabre.HANDSHAKE` action once more.
     */
    suspend fun connect(packageName: String): PluginInfo? {
        return try {
            connectMutex.withLock {
                shutdownActive()
                _status.value = SabreStatus.Handshaking(packageName)
                if (packageName.isBlank()) {
                    _status.value = SabreStatus.Error("Plugin not responding: empty package name")
                    return@withLock null
                }
                var outcome = attemptHandshake(packageName, prefixedHandshakeAction(packageName))
                var started = false
                if (outcome !is HandshakeOutcome.Success && outcome !is HandshakeOutcome.Invalid) {
                    val pluginLauncher = launcher
                    if (autoStartPlugin && pluginLauncher != null) {
                        started = try {
                            withContext(ioDispatcher) { pluginLauncher.launch(packageName) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            false
                        }
                        if (started) delay(PLUGIN_START_DELAY_MS)
                    }
                    outcome = attemptHandshake(packageName, prefixedHandshakeAction(packageName))
                    if (outcome !is HandshakeOutcome.Success && outcome !is HandshakeOutcome.Invalid) {
                        outcome = attemptHandshake(packageName, SabreProtocol.HANDSHAKE_ACTION)
                    }
                }
                when (outcome) {
                    is HandshakeOutcome.Success -> {
                        _active.value = outcome.plugin
                        _status.value = SabreStatus.Ready(outcome.plugin)
                        _lastFetchError.value = null
                        outcome.plugin
                    }
                    HandshakeOutcome.SendFailed -> {
                        _status.value = SabreStatus.Error("Plugin not responding ($packageName)")
                        null
                    }
                    HandshakeOutcome.Timeout -> {
                        val hint = if (started) {
                            " — plugin started, still no reply: open the plugin once and allow it"
                        } else {
                            ""
                        }
                        _status.value = SabreStatus.Error(
                            "Plugin not responding ($packageName): timeout after $handshakeTimeoutMs ms$hint"
                        )
                        null
                    }
                    HandshakeOutcome.Invalid -> {
                        _status.value = SabreStatus.Error("Invalid handshake reply from $packageName")
                        null
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _active.value = null
            _status.value = SabreStatus.Error("Plugin not responding ($packageName)")
            null
        }
    }

    /** One handshake round-trip using [action]; never throws for protocol failures. */
    private suspend fun attemptHandshake(packageName: String, action: String): HandshakeOutcome {
        return runInScope {
            val replies = CompletableDeferred<String?>()
            var unregister: (() -> Unit)? = null
            try {
                unregister = transport.registerReplyReceiver(SabreProtocol.DISCOVERY_RESPONSE_ACTION) { sender, data ->
                    if (data == null) return@registerReplyReceiver
                    if (sender != null && sender != packageName) return@registerReplyReceiver
                    replies.complete(data)
                }
                val sent = transport.sendToPlugin(
                    packageName,
                    action,
                    buildHandshakeRequest(hostPackage = hostPackage, hostName = hostName),
                    mapOf("response_action" to SabreProtocol.DISCOVERY_RESPONSE_ACTION)
                )
                if (!sent) return@runInScope HandshakeOutcome.SendFailed
                val data = withTimeoutOrNull(handshakeTimeoutMs) { replies.await() }
                    ?: return@runInScope HandshakeOutcome.Timeout
                val info = parseHandshakeResponse(data, packageName)
                if (info != null) HandshakeOutcome.Success(info) else HandshakeOutcome.Invalid
            } finally {
                unregister?.let { safeUnregister(it) }
            }
        }
    }

    private fun prefixedHandshakeAction(packageName: String): String = "$packageName.HANDSHAKE"

    // -----------------------------------------------------------------------------------------
    // Alert fetch
    // -----------------------------------------------------------------------------------------

    /**
     * Fetches alerts around [location]. Collects batches until `n_batches` arrived or the
     * per-fetch window elapsed ([batchTimeoutMs] after the first batch, capped at
     * [overallTimeoutMs] in total; defaults follow [SabreProtocol.BATCH_TIMEOUT_MS] and
     * [OVERALL_TIMEOUT_MS]). Alerts are deduplicated by `(alert_source, alert_id)`
     * and filtered to [sources] when it is non-empty. `is_response_accepted == false` alerts
     * are kept. Returns an empty list on failure and records [lastFetchError].
     */
    suspend fun fetchAlerts(
        location: DriverLocation,
        radiusM: Double = DEFAULT_RADIUS_M,
        sources: Set<String> = emptySet()
    ): List<SabreAlert> {
        val plugin = _active.value ?: return failFetch("No SABRE plugin connected")
        if (!location.lat.isFinite() || !location.lon.isFinite() ||
            !radiusM.isFinite() || radiusM <= 0.0
        ) {
            return failFetch("Invalid fetch request")
        }

        val requestId = UUID.randomUUID().toString()
        val responseAction = FETCH_RESPONSE_PREFIX + requestId.replace("-", "")

        return try {
            val outcome = runInScope {
                val replies = Channel<FetchReply>(Channel.UNLIMITED)
                var unregister: (() -> Unit)? = null
                try {
                    unregister = transport.registerReplyReceiver(responseAction) { sender, data ->
                        if (data == null) return@registerReplyReceiver
                        if (sender != null && sender != plugin.packageName) return@registerReplyReceiver
                        val reply = parseFetchReply(data, requestId) ?: return@registerReplyReceiver
                        replies.trySend(reply)
                    }
                    val payload = buildFetchRequest(
                        requestId = requestId,
                        lat = location.lat,
                        lon = location.lon,
                        radiusM = radiusM,
                        responseAction = responseAction
                    )
                    val sent = transport.sendToPlugin(plugin.packageName, plugin.requestAction, payload)
                    if (!sent) return@runInScope FetchOutcome.Failure("Plugin not responding")
                    collectBatches(requestId, replies, sources)
                } finally {
                    unregister?.let { safeUnregister(it) }
                    replies.close()
                }
            }
            when (outcome) {
                is FetchOutcome.Success -> {
                    _lastFetchError.value = null
                    outcome.alerts
                }
                is FetchOutcome.Failure -> {
                    // A failed fetch is not a lost connection: the plugin stays active / Ready;
                    // the error is surfaced through [lastFetchError] only.
                    _lastFetchError.value = outcome.message
                    emptyList()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failFetch("Plugin not responding")
        }
    }

    private suspend fun collectBatches(
        requestId: String,
        replies: Channel<FetchReply>,
        sources: Set<String>
    ): FetchOutcome {
        val startedAt = nowMs()
        var firstBatchAt: Long? = null
        var expectedBatches = 0
        var receivedBatches = 0
        val seenBatchIds = HashSet<Int>()
        val seenAlerts = HashSet<String>()
        val alerts = ArrayList<SabreAlert>()

        while (true) {
            val firstAt = firstBatchAt
            val deadline = if (firstAt == null) {
                startedAt + overallTimeoutMs
            } else {
                minOf(firstAt + batchTimeoutMs, startedAt + overallTimeoutMs)
            }
            val remaining = deadline - nowMs()
            if (remaining <= 0L) return timeoutFailure(firstAt, startedAt)

            val reply = withTimeoutOrNull(remaining) { replies.receive() }
                ?: return timeoutFailure(firstAt, startedAt)
            when (reply) {
                is FetchReply.Error -> return FetchOutcome.Failure(reply.message)
                is FetchReply.Batch -> {
                    if (reply.requestId != requestId) continue
                    if (firstBatchAt == null) firstBatchAt = nowMs()
                    expectedBatches = reply.nBatches
                    if (!seenBatchIds.add(reply.batchId)) continue
                    receivedBatches++
                    for (alert in reply.alerts) {
                        if (sources.isNotEmpty() && alert.source !in sources) continue
                        if (seenAlerts.add(alert.dedupeKey())) alerts += alert
                    }
                    if (receivedBatches >= expectedBatches) break
                }
            }
        }
        return FetchOutcome.Success(alerts)
    }

    private fun timeoutFailure(firstBatchAt: Long?, startedAt: Long): FetchOutcome {
        val message = if (firstBatchAt == null) {
            "Plugin not responding"
        } else {
            val waited = (nowMs() - firstBatchAt).coerceAtLeast(batchTimeoutMs)
            "Timeout after $waited ms"
        }
        return FetchOutcome.Failure(message)
    }

    private fun failFetch(message: String): List<SabreAlert> {
        _lastFetchError.value = message
        return emptyList()
    }

    // -----------------------------------------------------------------------------------------
    // Reporting / confirmation
    // -----------------------------------------------------------------------------------------

    /**
     * Reports a new alert at [location]. Only [AlertType.reportableTypes] can be reported;
     * [test] is the SABRE dry-run flag (`false` for real reports). `heading_deg` and
     * `altitude_m` fall back to `0.0` when the location layer has no value.
     */
    fun report(
        type: AlertType,
        location: DriverLocation,
        isOpposite: Boolean,
        timeDeltaS: Int = 0,
        test: Boolean = false
    ): Boolean {
        return try {
            val plugin = _active.value ?: return false
            if (type !in AlertType.reportableTypes) return false
            if (!location.lat.isFinite() || !location.lon.isFinite()) return false
            val heading = location.headingDeg?.takeIf { it.isFinite() } ?: 0.0
            val altitude = location.altitudeM?.takeIf { it.isFinite() } ?: 0.0
            val payload = buildReportRequest(
                lat = location.lat,
                lon = location.lon,
                headingDeg = heading,
                altitudeM = altitude,
                type = type,
                isOpposite = isOpposite,
                timeDeltaS = timeDeltaS,
                test = test
            )
            safeSend(plugin.packageName, plugin.reportAction, payload)
        } catch (e: Exception) {
            false
        }
    }

    /** Confirms an alert the plugin offered for confirmation (`is_response_accepted != false`). */
    fun confirm(alert: SabreAlert, location: DriverLocation, test: Boolean = false): Boolean {
        return try {
            val plugin = _active.value ?: return false
            if (alert.responseAccepted == false) return false
            val action = plugin.confirmAction?.takeIf { it.isNotBlank() } ?: return false
            if (!location.lat.isFinite() || !location.lon.isFinite()) return false
            val payload = buildConfirmRequest(location.lat, location.lon, alert.id, test)
            safeSend(plugin.packageName, action, payload)
        } catch (e: Exception) {
            false
        }
    }

    /** Discards an alert the plugin offered for confirmation (`is_response_accepted != false`). */
    fun discard(alert: SabreAlert, location: DriverLocation, test: Boolean = false): Boolean {
        return try {
            val plugin = _active.value ?: return false
            if (alert.responseAccepted == false) return false
            val action = plugin.discardAction?.takeIf { it.isNotBlank() } ?: return false
            if (!location.lat.isFinite() || !location.lon.isFinite()) return false
            val payload = buildDiscardRequest(location.lat, location.lon, alert.id, test)
            safeSend(plugin.packageName, action, payload)
        } catch (e: Exception) {
            false
        }
    }

    // -----------------------------------------------------------------------------------------
    // Shutdown
    // -----------------------------------------------------------------------------------------

    /** Sends the empty shutdown broadcast (when the plugin declares `shutdown_action`) and clears the active plugin. */
    fun shutdown() {
        shutdownActive()
        if (_status.value !is SabreStatus.Handshaking) _status.value = SabreStatus.Idle
    }

    /** Alias of [shutdown]. */
    fun disconnect() = shutdown()

    private fun shutdownActive() {
        val plugin = _active.value ?: return
        val action = plugin.shutdownAction?.takeIf { it.isNotBlank() }
        if (action != null) safeSend(plugin.packageName, action, buildShutdownExtra())
        _active.value = null
    }

    // -----------------------------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------------------------

    private fun safeSend(packageName: String, action: String, data: String): Boolean =
        try {
            transport.sendToPlugin(packageName, action, data)
        } catch (e: Exception) {
            false
        }

    private fun safeUnregister(unregister: () -> Unit) {
        try {
            unregister()
        } catch (e: Exception) {
            // Already unregistered.
        }
    }

    /** Runs the request wait on [ioDispatcher] as a child of [scope], without failing the scope. */
    private suspend fun <T> runInScope(block: suspend () -> T): T {
        val deferred = scope.async(ioDispatcher) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        return deferred.await().getOrThrow()
    }

    companion object {
        const val DEFAULT_RADIUS_M = 8000.0

        /**
         * WzSabre answers a fetch request once its Waze source has replied, which routinely takes
         * 15–30 s on the first request. 35 s keeps slow-but-valid replies instead of failing them.
         */
        const val OVERALL_TIMEOUT_MS = 35_000L
        private const val FETCH_RESPONSE_PREFIX = "app.sabre.RADARWAY_FETCH_RESPONSE_"

        /** Time given to a just-started plugin to bring its foreground service up before a retry. */
        const val PLUGIN_START_DELAY_MS = 1_600L
    }
}

private sealed interface HandshakeOutcome {
    data class Success(val plugin: PluginInfo) : HandshakeOutcome
    data object SendFailed : HandshakeOutcome
    data object Timeout : HandshakeOutcome
    data object Invalid : HandshakeOutcome
}

private sealed interface FetchOutcome {
    data class Success(val alerts: List<SabreAlert>) : FetchOutcome
    data class Failure(val message: String) : FetchOutcome
}
