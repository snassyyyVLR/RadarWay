package com.radarway.app.nav

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal blocking HTTP helper on top of [HttpURLConnection] (no third-party client).
 *
 * Both methods block the calling thread: Android callers must run them on `Dispatchers.IO`.
 * Bodies are exchanged as UTF-8. No `User-Agent` is added here; callers pass one in `headers`
 * when the service requires it (Nominatim does).
 */
object Http {

    /**
     * GETs [url], following redirects, and returns the response body as UTF-8.
     *
     * @throws IOException on a non-2xx status (`"HTTP <code> for <url>: <first 200 chars>"`) or
     *   any connection / read failure.
     */
    @Throws(IOException::class)
    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15_000,
        readTimeoutMs: Int = 20_000
    ): String {
        val connection = open(url, "GET", headers, timeoutMs, readTimeoutMs)
        try {
            return readBody(connection, url)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * POSTs [body] (UTF-8) to [url] and returns the response body as UTF-8.
     *
     * `Content-Type` defaults to `application/json` and `Accept` defaults to `application/json`
     * unless [headers] already sets them (header names are compared case-insensitively).
     *
     * @throws IOException on a non-2xx status (`"HTTP <code> for <url>: <first 200 chars>"`) or
     *   any connection / read failure.
     */
    @Throws(IOException::class)
    fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000
    ): String {
        val merged = LinkedHashMap<String, String>(headers)
        if (merged.keys.none { it.equals("Content-Type", ignoreCase = true) }) {
            merged["Content-Type"] = "application/json"
        }
        if (merged.keys.none { it.equals("Accept", ignoreCase = true) }) {
            merged["Accept"] = "application/json"
        }
        val connection = open(url, "POST", merged, timeoutMs, readTimeoutMs)
        try {
            connection.doOutput = true
            connection.connect()
            connection.outputStream.use { out -> out.write(body.toByteArray(StandardCharsets.UTF_8)) }
            return readBody(connection, url)
        } finally {
            connection.disconnect()
        }
    }

    private fun open(
        url: String,
        method: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        readTimeoutMs: Int
    ): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = timeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        for ((name, value) in headers) connection.setRequestProperty(name, value)
        return connection
    }

    private fun readBody(connection: HttpURLConnection, url: String): String {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) } ?: ""
        if (code !in 200..299) {
            throw IOException("HTTP $code for $url: ${text.take(200)}")
        }
        return text
    }
}
