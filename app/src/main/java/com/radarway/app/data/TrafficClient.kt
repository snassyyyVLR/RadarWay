package com.radarway.app.data

import com.radarway.app.core.TrafficSegment
import com.radarway.app.core.TrafficSheet
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Client for the shared TomTom traffic flow sheet (the only file every RadarWay client reads —
 * the app never calls TomTom itself). The sheet is produced on the snassyyy host by
 * `tools/traffic/tomtom_sheet.py` and served read-only over HTTPS:
 *
 *  - `[base]/manifest.json`   tiny JSON, rewritten every ~2 min (`generated_at` epoch seconds)
 *  - `[base]/sheet.json.gz`   gzip JSON `{"generated_at":…,"segments":[…]}` (~6 MB gz)
 *
 * [fetchText] / [fetchGzipText] are injectable so unit tests never touch the network; parsing is
 * pure ([TrafficSheet.parseSheet]).
 */
class TrafficClient(
    private val fetchText: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            com.radarway.app.nav.Http.get(url, mapOf("User-Agent" to "RadarWay/0.24 (Android)"), timeoutMs = 10_000, readTimeoutMs = 15_000)
        }
    },
    private val fetchGzipText: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) { readGzipText(url) }
    },
    private val baseUrl: String = DEFAULT_BASE_URL
) {
    /** Polls `[base]/manifest.json`; returns its `generated_at` (epoch seconds) or null on failure. */
    suspend fun manifestGeneratedAt(): Long? {
        val body = try {
            fetchText("$baseUrl/manifest.json")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return parseManifestGeneratedAt(body)
    }

    /** Downloads and parses `[base]/sheet.json.gz`; empty on failure, never throws except cancellation. */
    suspend fun sheet(): List<TrafficSegment> {
        val body = try {
            fetchGzipText("$baseUrl/sheet.json.gz")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList()
        }
        return TrafficSheet.parseSheet(body)
    }

    companion object {
        /** Base URL of the shared traffic sheet (snassyyy hosting). */
        const val DEFAULT_BASE_URL: String = "https://traffic.snassyyy.eu"

        /** `generated_at` (epoch seconds) of a manifest JSON, or null when unreadable. */
        internal fun parseManifestGeneratedAt(json: String?): Long? {
            if (json.isNullOrBlank()) return null
            return try {
                val value = JSONObject(json).optLong("generated_at", -1L)
                if (value > 0L) value else null
            } catch (_: Exception) {
                null
            }
        }

        /** GETs a gzip file and returns its decompressed UTF-8 text (IOException on any failure). */
        @Throws(IOException::class)
        private fun readGzipText(url: String): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "RadarWay/0.24 (Android)")
            connection.setRequestProperty("Accept-Encoding", "identity")
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("HTTP $code for $url")
                val raw = connection.inputStream.use { input ->
                    GZIPInputStream(input).use { gz ->
                        val out = ByteArrayOutputStream(1 shl 16)
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = gz.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                }
                return raw.toString(Charsets.UTF_8)
            } finally {
                connection.disconnect()
            }
        }
    }
}
