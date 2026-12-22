package com.radarway.app.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** State of the in-app APK download owned by the engine (survives the Activity). */
sealed class UpdateDownloadState {
    /** Nothing downloaded yet (or the update banner was never acted on). */
    object Idle : UpdateDownloadState()

    /** Download running: [totalBytes] is `<= 0` while unknown. */
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : UpdateDownloadState() {
        /** Fraction in `0..1`, or -1 while the total size is unknown. */
        val fraction: Float
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                -1f
            }
    }

    /** The APK is on disk and ready to hand to the system installer. */
    data class Ready(val apkFile: File, val version: String) : UpdateDownloadState()

    /** The last download attempt failed; [Retry][com.radarway.app.drive.DriveEngine.downloadUpdate]. */
    data class Failed(val message: String) : UpdateDownloadState()
}

/**
 * Downloads a release APK straight into the app's private cache, authenticated with the same
 * built-in (or overridden) GitHub token the update check uses, so users never open GitHub.
 *
 * Private-repository assets are fetched from the GitHub API asset URL
 * (`https://api.github.com/repos/…/releases/assets/<id>`) with
 * `Accept: application/octet-stream` and `Authorization: Bearer <token>`. GitHub answers with a
 * redirect to a short-lived signed storage URL on another host; the redirect is followed
 * manually and the `Authorization` header is dropped when the host changes (signed URLs reject
 * an extra auth header).
 *
 * Pure helpers ([apkFileName], [apkDir], [hostOf]) are unit-tested; [downloadTo] does the I/O.
 */
class UpdateDownloader {

    /**
     * Downloads [url] into [file] (via a `.part` temp file that is renamed on success) and
     * returns [file]. Calls [onProgress] after every 64 KiB chunk (throttled to whole percents
     * when the total is known). Throws [IOException] on any failure (HTTP error, network error,
     * size mismatch) after deleting the partial file. Cancellation propagates.
     */
    suspend fun downloadTo(
        file: File,
        url: String,
        token: String?,
        expectedSizeBytes: Long = -1L,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val part = File(file.parentFile, file.name + ".part")
        if (part.exists()) part.delete()
        val connection = openWithRedirects(url, token)
        try {
            val total = connection.contentLengthLong.takeIf { it > 0L }
                ?: expectedSizeBytes.takeIf { it > 0L }
                ?: -1L
            var downloaded = 0L
            var lastReportedPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt() else -1
                        if (percent != lastReportedPercent) {
                            lastReportedPercent = percent
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            if (downloaded <= 0L) throw IOException("Empty download")
            if (expectedSizeBytes > 0L && downloaded != expectedSizeBytes) {
                throw IOException("Incomplete download ($downloaded of $expectedSizeBytes bytes)")
            }
            if (file.exists()) file.delete()
            if (!part.renameTo(file)) {
                part.copyTo(file, overwrite = true)
                part.delete()
            }
            onProgress(downloaded, total)
            file
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            if (e is IOException) throw e
            throw IOException(e.message ?: "download failed", e)
        } finally {
            try {
                connection.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        const val BUFFER_BYTES = 64 * 1024

        /** Maximum number of redirects followed for one download (GitHub uses one). */
        const val MAX_REDIRECTS = 5

        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000

        /** Directory (under the app cache) where downloaded update APKs are stored. */
        fun apkDir(cacheDir: File): File = File(cacheDir, "updates")

        /** File name of the downloaded APK for release [version], e.g. `RadarWay-0.12.apk`. */
        fun apkFileName(version: String): String {
            val safe = version.trim()
                .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .trim('.', '_')
                .ifEmpty { "update" }
            return "RadarWay-$safe.apk"
        }

        /** Host part of [url] (lower-case), or null when it cannot be parsed. */
        fun hostOf(url: String): String? = try {
            URI(url).host?.lowercase()
        } catch (_: Exception) {
            null
        }

        /** True when an authorization header may be forwarded from [fromUrl] to [toUrl]. */
        fun keepAuthAcrossRedirect(fromUrl: String, toUrl: String): Boolean {
            val fromHost = hostOf(fromUrl) ?: return false
            val toHost = hostOf(toUrl) ?: return false
            return fromHost == toHost
        }

        /**
         * Opens [url] for a binary download, following redirects manually (max [MAX_REDIRECTS])
         * and dropping the `Authorization` header when a redirect leaves the original host.
         * Returns an open connection positioned at the first 2xx response; throws [IOException]
         * for HTTP errors.
         */
        fun openWithRedirects(url: String, token: String?): HttpURLConnection {
            var currentUrl = url
            var sendAuth = !token.isNullOrBlank()
            var hops = 0
            while (true) {
                val connection = URL(currentUrl).openConnection() as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", "RadarWay (Android)")
                connection.setRequestProperty("Accept", "application/octet-stream")
                if (sendAuth) connection.setRequestProperty("Authorization", "Bearer ${token!!.trim()}")
                val code = connection.responseCode
                if (code in 300..399 && code != 304) {
                    val location = connection.getHeaderField("Location")
                    connection.disconnect()
                    if (location.isNullOrBlank()) throw IOException("Redirect without Location")
                    val resolved = try {
                        URI(currentUrl).resolve(location).toString()
                    } catch (e: Exception) {
                        throw IOException("Bad redirect target", e)
                    }
                    hops++
                    if (hops > MAX_REDIRECTS) throw IOException("Too many redirects")
                    sendAuth = sendAuth && keepAuthAcrossRedirect(currentUrl, resolved)
                    currentUrl = resolved
                    continue
                }
                if (code !in 200..299) {
                    connection.disconnect()
                    throw IOException("HTTP $code")
                }
                return connection
            }
        }
    }
}
