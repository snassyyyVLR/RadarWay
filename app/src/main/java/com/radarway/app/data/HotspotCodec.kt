package com.radarway.app.data

import com.radarway.app.core.HotspotEvent
import com.radarway.app.core.HotspotKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON round-trip of the local control-hotspot log (`{"events":[…]}`), stored as one string in a
 * DataStore preference. Pure: no Android, unit-tested in JVM.
 *
 * Each event: `{"id":"…","lat":48.8,"lon":2.3,"ts":1700000000000,"k":"police","r":"D 606"}`.
 */
object HotspotCodec {

    /** Serialises [events] (invalid entries are skipped). */
    fun toJson(events: List<HotspotEvent>): String {
        val array = JSONArray()
        for (e in events) {
            if (!e.lat.isFinite() || !e.lon.isFinite() || e.id.isBlank()) continue
            val obj = JSONObject()
                .put("id", e.id)
                .put("lat", e.lat)
                .put("lon", e.lon)
                .put("ts", e.reportTsMs)
                .put("k", e.kind.code)
            val road = e.road?.trim()?.takeIf { it.isNotEmpty() }
            if (road != null) obj.put("r", road)
            array.put(obj)
        }
        return JSONObject().put("events", array).toString()
    }

    /** Parses the stored JSON; null/blank/corrupt input yields an empty list. Duplicate ids keep the first. */
    fun fromJson(json: String?): List<HotspotEvent> {
        if (json.isNullOrBlank()) return emptyList()
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<HotspotEvent>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty() || !seen.add(id)) continue
            val lat = obj.optDouble("lat", Double.NaN)
            val lon = obj.optDouble("lon", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
            val kind = HotspotKind.fromCode(obj.optString("k", "")) ?: continue
            val ts = obj.optLong("ts", 0L)
            val road = obj.optString("r", "").trim().takeIf { it.isNotEmpty() }
            out += HotspotEvent(id = id, lat = lat, lon = lon, reportTsMs = ts, kind = kind, road = road)
        }
        return out
    }
}
