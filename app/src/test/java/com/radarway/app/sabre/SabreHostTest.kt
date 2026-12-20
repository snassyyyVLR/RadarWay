package com.radarway.app.sabre

import com.radarway.app.core.AlertType
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.SabreProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [SabreHost] and the wire codec with a synchronous fake [SabreTransport].
 *
 * The host awaits replies on `ioDispatcher` inside `scope`. `Dispatchers.Unconfined` plus the
 * `runBlocking` scope lets canned replies delivered synchronously from `sendToPlugin` complete
 * the call without real waiting and without `kotlinx-coroutines-test`.
 */
class SabreHostTest {

    @Test
    fun connect_handshakeSuccess_parsesReplyAndSendsSpecRequest() = runBlocking {
        val transport = FakeTransport()
        val host = host(transport)
        val info = host.connect(FAKE_PLUGIN)!!

        assertEquals("fake", info.id)
        assertEquals("Fake plugin", info.name)
        assertEquals(FAKE_PLUGIN, info.packageName)
        assertEquals("1.0", info.version)
        assertEquals(1, info.protocolVersion)
        assertEquals(listOf("waze", "chp"), info.supportedSources)
        assertEquals("$FAKE_PLUGIN.FETCH", info.requestAction)
        assertEquals("$FAKE_PLUGIN.REPORT", info.reportAction)
        assertEquals("$FAKE_PLUGIN.CONFIRM", info.confirmAction)
        assertEquals("$FAKE_PLUGIN.DISCARD", info.discardAction)
        assertEquals("$FAKE_PLUGIN.SHUTDOWN", info.shutdownAction)
        assertEquals(info, host.active.value)
        assertEquals(SabreStatus.Ready(info), host.status.value)
        assertTrue(transport.receivers.isEmpty()) // reply receiver unregistered

        val sent = transport.sent.single()
        assertEquals(FAKE_PLUGIN, sent.packageName)
        assertEquals("$FAKE_PLUGIN.HANDSHAKE", sent.action)
        val body = JSONObject(sent.data)
        assertEquals(SabreProtocol.PROTOCOL_VERSION, body.getInt("protocol_version"))
        assertEquals(SabreProtocol.DISCOVERY_RESPONSE_ACTION, body.getString("response_action"))
    }

    @Test
    fun connect_invalidHandshakeReplies_setErrorAndClearActive() = runBlocking {
        val base = JSONObject(HANDSHAKE_REPLY)
        val cases = listOf(
            "wrong package_name" to JSONObject(base.toString()).put("package_name", "app.sabre.other"),
            "missing id" to JSONObject(base.toString()).apply { remove("id") },
            "non-app.sabre package" to JSONObject(base.toString()).put("package_name", "com.evil.plugin"),
            "protocol v2" to JSONObject(base.toString()).put("protocol_version", 2)
        )
        for ((label, reply) in cases) {
            val transport = FakeTransport().also { it.handshakeReply = reply.toString() }
            val host = host(transport)
            assertNull(label, host.connect(FAKE_PLUGIN))
            assertNull(label, host.active.value)
            assertEquals(label, "Invalid handshake reply from $FAKE_PLUGIN", (host.status.value as SabreStatus.Error).message)
            assertTrue(label, transport.receivers.isEmpty())
        }
    }

    @Test
    fun fetchAlerts_twoBatches_dedupesBySourceAndId() = runBlocking {
        val transport = FakeTransport().also {
            it.fetchReplies = { req ->
                val rid = req.getString("request_id")
                listOf(
                    fetchReply(rid, 2, 0, listOf(alert("a1"), alert("a2", source = "chp"))),
                    fetchReply(rid, 2, 1, listOf(alert("a2", source = "chp"), alert("a3"), alert("a1")))
                )
            }
        }
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)

        val alerts = host.fetchAlerts(DRIVER)

        assertEquals(listOf("a1", "a2", "a3"), alerts.map { it.id })
        assertEquals(listOf("waze", "chp", "waze"), alerts.map { it.source })
        assertNull(host.lastFetchError.value)
        assertTrue(host.status.value is SabreStatus.Ready)
        assertTrue(transport.receivers.isEmpty())

        val fetch = transport.sent.last { it.action == "$FAKE_PLUGIN.FETCH" }
        assertEquals(FAKE_PLUGIN, fetch.packageName)
        val body = JSONObject(fetch.data)
        assertEquals(DRIVER.lat, body.getDouble("lat"), 1e-9)
        assertEquals(DRIVER.lon, body.getDouble("lon"), 1e-9)
        assertEquals(SabreHost.DEFAULT_RADIUS_M, body.getDouble("radius_m"), 1e-9)
        assertTrue(body.getString("request_id").isNotBlank())
        assertTrue(body.getString("response_action").startsWith("app.sabre."))
    }

    @Test
    fun fetchAlerts_errorMessage_returnsEmptyListAndRecordsLastFetchError() = runBlocking {
        val transport = FakeTransport().also {
            it.fetchReplies = { req ->
                listOf(JSONObject().put("request_id", req.getString("request_id")).put("error_message", "rate limited").toString())
            }
        }
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)

        assertTrue(host.fetchAlerts(DRIVER).isEmpty())
        assertEquals("rate limited", host.lastFetchError.value)
        // A failed fetch is not a lost connection: the plugin stays active / Ready.
        assertTrue(host.status.value is SabreStatus.Ready)
        assertEquals(FAKE_PLUGIN, host.active.value?.packageName)
    }

    @Test
    fun fetchAlerts_filtersByRequestedSources() = runBlocking {
        val transport = FakeTransport().also {
            it.fetchReplies = { req ->
                val rid = req.getString("request_id")
                listOf(fetchReply(rid, 1, 0, listOf(alert("w1", source = "waze"), alert("c1", source = "chp"), alert("l1", source = "lcs"))))
            }
        }
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)

        val alerts = host.fetchAlerts(DRIVER, radiusM = 4000.0, sources = setOf("chp"))

        assertEquals(listOf("c1"), alerts.map { it.id })
        assertEquals(4000.0, JSONObject(transport.sent.last().data).getDouble("radius_m"), 1e-9)
    }

    @Test
    fun fetchAlerts_withoutPlugin_returnsEmptyAndRecordsError() = runBlocking {
        val transport = FakeTransport()
        val host = host(transport)
        assertTrue(host.fetchAlerts(DRIVER).isEmpty())
        assertEquals("No SABRE plugin connected", host.lastFetchError.value)
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun wireParser_normalizesTimestampAndHeading_andSkipsMalformedAlerts() {
        val parser = AlertWireParser()
        val seconds = parser.parseAlert(alert("a1", reportTs = 1_700_000_000L, heading = SabreProtocol.HEADING_UNKNOWN))!!
        assertEquals(1_700_000_000_000L, seconds.reportTs)
        assertNull(seconds.headingDeg)
        assertNull(seconds.confirmTs)
        assertEquals(AlertType.POLICE_HIDING, seconds.type)

        val millis = parser.parseAlert(alert("a2", reportTs = 1_700_000_000_123L, heading = -90.0))!!
        assertEquals(1_700_000_000_123L, millis.reportTs)
        assertEquals(270.0, millis.headingDeg!!, 1e-9)

        val array = JSONArray()
            .put(alert("ok1"))
            .put(alert("bad-lat").put("lat", "not-a-number"))
            .put(JSONObject().put("alert_source", "waze").put("type", "POLICE_HIDING").put("lat", 1.0).put("lon", 2.0))
            .put(alert("no-type").put("type", ""))
            .put(JSONObject.NULL)
            .put(alert("ok2"))
        assertEquals(listOf("ok1", "ok2"), parser.parseAlerts(array).map { it.id })
    }

    @Test
    fun report_usesWireCodeForEveryReportableType_andRejectsUnreportable() = runBlocking {
        val transport = FakeTransport()
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)

        for (type in AlertType.reportableTypes) {
            transport.sent.clear()
            assertTrue("report should be sent for $type", host.report(type, DRIVER, isOpposite = true, timeDeltaS = 5, test = true))
            val sent = transport.sent.single()
            assertEquals(FAKE_PLUGIN, sent.packageName)
            assertEquals("$FAKE_PLUGIN.REPORT", sent.action)
            val body = JSONObject(sent.data)
            assertEquals(type.name, type.wireCode, body.getString("type"))
            assertEquals(DRIVER.lat, body.getDouble("lat"), 1e-9)
            assertEquals(DRIVER.lon, body.getDouble("lon"), 1e-9)
            assertEquals(DRIVER.headingDeg!!, body.getDouble("heading_deg"), 1e-9)
            assertEquals(DRIVER.altitudeM!!, body.getDouble("altitude_m"), 1e-9)
            assertEquals(true, body.getBoolean("is_opposite"))
            assertEquals(5, body.getInt("time_delta_s"))
            assertEquals(true, body.getBoolean("test"))
        }

        transport.sent.clear()
        assertFalse(host.report(AlertType.END_OF_TAILBACK, DRIVER, isOpposite = false))
        assertFalse(host.report(AlertType.UNKNOWN, DRIVER, isOpposite = false))
        assertTrue(transport.sent.isEmpty())

        assertTrue(host.report(AlertType.POLICE_HIDING, DRIVER, isOpposite = false))
        val body = JSONObject(transport.sent.single().data)
        assertEquals("POLICE_HIDING", body.getString("type"))
        assertEquals(false, body.getBoolean("test"))
        assertEquals(false, body.getBoolean("is_opposite"))
    }

    @Test
    fun confirmAndDiscard_gateOnResponseAccepted() = runBlocking {
        val transport = FakeTransport()
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)
        val parser = AlertWireParser()
        val accepted = parser.parseAlert(alert("a1", responseAccepted = true))!!
        val refused = parser.parseAlert(alert("a2", responseAccepted = false))!!
        val unspecified = parser.parseAlert(alert("a3"))!!

        assertTrue(host.confirm(accepted, DRIVER, test = true))
        val confirm = transport.sent.last()
        assertEquals("$FAKE_PLUGIN.CONFIRM", confirm.action)
        assertEquals("a1", JSONObject(confirm.data).getString("alert_id"))
        assertEquals(true, JSONObject(confirm.data).getBoolean("test"))

        assertTrue(host.discard(unspecified, DRIVER))
        val discard = transport.sent.last()
        assertEquals("$FAKE_PLUGIN.DISCARD", discard.action)
        assertEquals("a3", JSONObject(discard.data).getString("alert_id"))
        assertEquals(DRIVER.lat, JSONObject(discard.data).getDouble("lat"), 1e-9)
        assertEquals(DRIVER.lon, JSONObject(discard.data).getDouble("lon"), 1e-9)
        assertEquals(false, JSONObject(discard.data).getBoolean("test"))

        transport.sent.clear()
        assertFalse(host.confirm(refused, DRIVER))
        assertFalse(host.discard(refused, DRIVER))
        assertTrue(transport.sent.isEmpty())
    }

    @Test
    fun shutdown_sendsEmptyBroadcastAndClearsActive() = runBlocking {
        val transport = FakeTransport()
        val host = host(transport)
        check(host.connect(FAKE_PLUGIN) != null)

        host.shutdown()

        assertNull(host.active.value)
        assertEquals(SabreStatus.Idle, host.status.value)
        val last = transport.sent.last()
        assertEquals(FAKE_PLUGIN, last.packageName)
        assertEquals("$FAKE_PLUGIN.SHUTDOWN", last.action)
        assertEquals("", last.data)

        val countBefore = transport.sent.size
        assertTrue(host.fetchAlerts(DRIVER).isEmpty())
        assertEquals("No SABRE plugin connected", host.lastFetchError.value)
        assertEquals(countBefore, transport.sent.size)
    }

    // --- fixtures -------------------------------------------------------------------------------

    private fun CoroutineScope.host(transport: FakeTransport): SabreHost =
        SabreHost(transport = transport, inventory = EmptyInventory, scope = this, ioDispatcher = Dispatchers.Unconfined)

    private object EmptyInventory : PluginInventory {
        override fun installedSabrePlugins(): List<InstalledPlugin> = emptyList()
    }

    /** Records sent broadcasts; answers handshake and fetch requests synchronously from canned replies. */
    private class FakeTransport : SabreTransport {
        data class Sent(val packageName: String, val action: String, val data: String)

        val sent = mutableListOf<Sent>()
        val receivers = mutableMapOf<String, (String?, String?) -> Unit>()
        var handshakeReply: String? = HANDSHAKE_REPLY
        var sendResult = true
        var fetchReplies: (JSONObject) -> List<String> = { emptyList() }

        override fun sendToPlugin(packageName: String, action: String, data: String): Boolean {
            sent += Sent(packageName, action, data)
            if (sendResult) deliver(action, data)
            return sendResult
        }

        private fun deliver(action: String, data: String) {
            if (action == SabreProtocol.HANDSHAKE_ACTION || action.endsWith(".HANDSHAKE")) {
                handshakeReply?.let { reply(SabreProtocol.DISCOVERY_RESPONSE_ACTION, it) }
                return
            }
            val request = runCatching { JSONObject(data) }.getOrNull() ?: return
            val responseAction = request.optString("response_action").takeIf { it.isNotBlank() } ?: return
            fetchReplies(request).forEach { reply(responseAction, it) }
        }

        override fun registerReplyReceiver(responseAction: String, onReply: (String?, String?) -> Unit): () -> Unit {
            receivers[responseAction] = onReply
            return { receivers.remove(responseAction) }
        }

        fun reply(action: String, data: String?, sender: String? = null) {
            receivers[action]?.invoke(sender, data)
        }
    }

    private companion object {
        const val FAKE_PLUGIN = "app.sabre.fake"

        val DRIVER = DriverLocation(
            lat = 48.8566, lon = 2.3522, headingDeg = 135.0, speedMps = 12.5f,
            altitudeM = 35.0, accuracyM = 5.0f, timestampMs = 1_700_000_000_000L
        )

        val HANDSHAKE_REPLY: String = JSONObject()
            .put("package_name", FAKE_PLUGIN).put("id", "fake").put("name", "Fake plugin").put("version", "1.0")
            .put("protocol_version", 1).put("supported_sources", JSONArray().put("waze").put("chp"))
            .put("request_action", "$FAKE_PLUGIN.FETCH").put("report_action", "$FAKE_PLUGIN.REPORT")
            .put("confirm_action", "$FAKE_PLUGIN.CONFIRM").put("discard_action", "$FAKE_PLUGIN.DISCARD")
            .put("shutdown_action", "$FAKE_PLUGIN.SHUTDOWN")
            .toString()

        fun alert(
            id: String,
            source: String = "waze",
            type: String = "POLICE_HIDING",
            reportTs: Any = 1_700_000_000L,
            heading: Any = 90.0,
            responseAccepted: Boolean? = null
        ): JSONObject {
            val obj = JSONObject()
                .put("alert_source", source).put("alert_id", id).put("type", type)
                .put("lat", 48.8566).put("lon", 2.3522).put("heading_deg", heading)
                .put("street_name", "Rue de Rivoli").put("report_ts", reportTs).put("confirm_ts", JSONObject.NULL)
            if (responseAccepted != null) obj.put("is_response_accepted", responseAccepted)
            return obj
        }

        fun fetchReply(requestId: String, nBatches: Int, batchId: Int, alerts: List<JSONObject>): String {
            val array = JSONArray()
            alerts.forEach { array.put(it) }
            return JSONObject()
                .put("request_id", requestId)
                .put("error_message", JSONObject.NULL)
                .put("response", JSONObject().put("n_batches", nBatches).put("batch_id", batchId).put("alerts", array))
                .toString()
        }
    }
}
