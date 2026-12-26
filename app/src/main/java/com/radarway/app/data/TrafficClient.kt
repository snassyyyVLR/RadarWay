package com.radarway.app.data

import com.radarway.app.core.TrafficData
import com.radarway.app.core.TrafficSheet
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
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
 *  - `[base]/sheet.json.gz`   gzip JSON `{"generated_at":…,"segments":[…]}` (~6 MB gz, ~29 MB JSON)
 *
 * The sheet is parsed straight off the decompressed stream ([TrafficSheet.parseSheetData]) on the
 * IO dispatcher: no JSON DOM, no giant intermediate string, nothing on the main thread.
 * [fetchText] / [openSheetStream] are injectable so unit tests never touch the network.
 */
class TrafficClient(
    private val fetchText: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            com.radarway.app.nav.Http.get(url, mapOf("User-Agent" to "RadarWay/0.25 (Android)"), timeoutMs = 10_000, readTimeoutMs = 15_000)
        }
    },
    private val openSheetStream: suspend (url: String) -> InputStream = { url ->
        withContext(Dispatchers.IO) { openSheetConnection(url) }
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

    /**
     * Downloads and parses `[base]/sheet.json.gz` on the IO dispatcher; null on failure (HTTP
     * error, broken gzip, unreadable JSON), never throws except cancellation.
     */
    suspend fun sheet(): TrafficData? {
        return try {
            withContext(Dispatchers.IO) {
                openSheetStream("$baseUrl/sheet.json.gz").use { raw ->
                    GZIPInputStream(raw.buffered(1 shl 15)).use { gz ->
                        InputStreamReader(gz.buffered(1 shl 16), Charsets.UTF_8).use { reader ->
                            TrafficSheet.parseSheetData(reader)
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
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

        /**
         * Opens the HTTP response body of the gzip file (still compressed); the returned stream
         * disconnects the connection when closed. IOException on any HTTP failure.
         */
        @Throws(IOException::class)
        private fun openSheetConnection(url: String): InputStream {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "RadarWay/0.25 (Android)")
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code !in 200..299) {
                connection.disconnect()
                throw IOException("HTTP $code for $url")
            }
            val body = connection.inputStream
            return object : FilterInputStream(body) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        connection.disconnect()
                    }
                }
            }
        }
    }
}
