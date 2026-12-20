package com.radarway.app.sabre

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the Waze/WzSabre fetch reply shape: `error_message` is JSON `null` in every
 * good response, and org.json's `optString` turns that into the string "null" — which used to make
 * every valid batch look like an error+response conflict and get dropped ("WzSabre · 0 alerts",
 * "Plugin not responding").
 */
class SabreFetchReplyTest {

    private val requestId = "14c0ce86-64fe-4d01-8ec4-da0d3f7dfc54"

    private fun reply(errorMessage: Any?, response: Any?): String = JSONObject()
        .put("request_id", requestId)
        .put("error_message", errorMessage ?: JSONObject.NULL)
        .put("response", response ?: JSONObject.NULL)
        .toString()

    private val batchResponse = JSONObject()
        .put("n_batches", 1)
        .put("batch_id", 0)
        .put(
            "alerts",
            org.json.JSONArray().put(
                JSONObject()
                    .put("alert_source", "waze")
                    .put("alert_id", "alert-1089069934/a3188fc6")
                    .put("type", "POLICE")
                    .put("lat", 48.278232)
                    .put("lon", 3.220058)
                    .put("heading_deg", 317.0)
                    .put("street_name", JSONObject.NULL)
                    .put("report_ts", 1797732209L)
                    .put("confirm_ts", JSONObject.NULL)
                    .put("confirm_count", 2)
            )
        )

    @Test
    fun nullErrorMessageWithResponse_parsesAsABatch() {
        val parsed = parseFetchReply(reply(null, batchResponse), requestId)
        assertNotNull(parsed)
        assertTrue(parsed is FetchReply.Batch)
        val batch = parsed as FetchReply.Batch
        assertEquals(requestId, batch.requestId)
        assertEquals(1, batch.nBatches)
        assertEquals(0, batch.batchId)
        assertEquals(1, batch.alerts.size)
        val alert = batch.alerts.single()
        assertEquals("waze", alert.source)
        assertEquals("alert-1089069934/a3188fc6", alert.id)
        assertEquals(com.radarway.app.core.AlertType.POLICE_VISIBLE, alert.type)
        assertEquals(48.278232, alert.lat, 1e-9)
        assertEquals(317.0, alert.headingDeg ?: 0.0, 1e-9)
        assertNull(alert.confirmTs)
        assertEquals("", alert.streetName)
    }

    @Test
    fun stringErrorMessage_parsesAsError() {
        val parsed = parseFetchReply(reply("plugin error: timeout", null), requestId)
        assertNotNull(parsed)
        assertTrue(parsed is FetchReply.Error)
        assertEquals("plugin error: timeout", (parsed as FetchReply.Error).message)
    }

    @Test
    fun emptyStringErrorMessageWithResponse_parsesAsABatch() {
        val parsed = parseFetchReply(reply("", batchResponse), requestId)
        assertTrue(parsed is FetchReply.Batch)
    }

    @Test
    fun requestIdMismatch_returnsNull() {
        assertNull(parseFetchReply(reply(null, batchResponse), "another-request-id"))
    }

    @Test
    fun missingResponseAndError_returnsNull() {
        assertNull(parseFetchReply(reply(null, null), requestId))
    }

    @Test
    fun garbageBody_returnsNull() {
        assertNull(parseFetchReply("<html>403</html>", requestId))
        assertNull(parseFetchReply("", requestId))
        assertNull(parseFetchReply(null, requestId))
    }
}
