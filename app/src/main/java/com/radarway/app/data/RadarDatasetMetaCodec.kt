package com.radarway.app.data

import com.radarway.app.core.RadarDatasetMeta
import java.security.MessageDigest
import org.json.JSONException
import org.json.JSONObject

/**
 * Codec for the dataset metadata shipped as `assets/data/radars-fixes-france.meta.json`
 * (and mirrored on disk as `files/official-radars.meta.json` after a network refresh).
 *
 * The JSON produced by `tools/fetch-official-csv.mjs` uses camelCase keys
 * (`datasetLastUpdate`, `resourceUrl`, `fetchedAt`, ...). snake_case variants are accepted too so an
 * upstream change of casing does not silently empty the metadata.
 */
object RadarDatasetMetaCodec {

    /** Parse [json] into [RadarDatasetMeta]; blank or invalid input yields default metadata. */
    fun parse(json: String?): RadarDatasetMeta {
        if (json.isNullOrBlank()) return RadarDatasetMeta()
        val obj = try {
            JSONObject(json)
        } catch (e: JSONException) {
            return RadarDatasetMeta()
        }
        val updated = string(obj, "datasetLastUpdate")
            .ifBlank { string(obj, "resourceUpdatedAt") }
            .ifBlank { string(obj, "updated") }
            .ifBlank { string(obj, "dataset_last_update") }
            .ifBlank { string(obj, "resource_updated_at") }

        return RadarDatasetMeta(
            title = string(obj, "title"),
            source = string(obj, "source"),
            datasetUrl = string(obj, "datasetUrl").ifBlank { string(obj, "dataset_url") },
            resourceUrl = string(obj, "resourceUrl").ifBlank { string(obj, "resource_url") },
            license = string(obj, "license"),
            attribution = string(obj, "attribution"),
            updated = updated,
            fetchedAt = string(obj, "fetchedAt").ifBlank { string(obj, "fetched_at") },
            bytes = long(obj, "bytes"),
            sha256 = string(obj, "sha256")
        )
    }

    /** Serialise [meta] using the same camelCase keys the bundled metadata file uses. */
    fun toJson(meta: RadarDatasetMeta): String {
        val obj = JSONObject()
        obj.put("title", meta.title)
        obj.put("source", meta.source)
        obj.put("datasetUrl", meta.datasetUrl)
        obj.put("resourceUrl", meta.resourceUrl)
        obj.put("license", meta.license)
        obj.put("attribution", meta.attribution)
        obj.put("datasetLastUpdate", meta.updated)
        obj.put("fetchedAt", meta.fetchedAt)
        obj.put("bytes", meta.bytes)
        obj.put("sha256", meta.sha256)
        return obj.toString()
    }

    private fun string(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        val value = obj.opt(key) as? String ?: return ""
        return value.trim()
    }

    private fun long(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) return 0L
        return when (val value = obj.opt(key)) {
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }
}

/** Lower-case hexadecimal SHA-256 of [bytes]. */
fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = "0123456789abcdef"
    val sb = StringBuilder(digest.size * 2)
    for (b in digest) {
        val v = b.toInt() and 0xFF
        sb.append(hex[v ushr 4]).append(hex[v and 0x0F])
    }
    return sb.toString()
}
