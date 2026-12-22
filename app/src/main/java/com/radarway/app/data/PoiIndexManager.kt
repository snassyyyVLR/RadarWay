package com.radarway.app.data

import com.radarway.app.nav.PoiIndexStatus
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Progress of a POI-index download/install, owned by [PoiIndexManager]. */
sealed class PoiIndexDownloadState {
    /** Nothing happening. */
    data object Idle : PoiIndexDownloadState()

    /** Download running; [totalBytes] is `<= 0` while unknown. */
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : PoiIndexDownloadState() {
        val fraction: Float
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                -1f
            }
    }

    /** Download finished: verifying the checksum and swapping the new database in. */
    data object Installing : PoiIndexDownloadState()

    /** The new index is in place ([version] is the release tag suffix, e.g. `2026.12`). */
    data class Done(val version: String) : PoiIndexDownloadState()

    /** The last attempt failed; the previous index (if any) is untouched. */
    data class Failed(val message: String) : PoiIndexDownloadState()
}

/**
 * A published POI index: one GitHub release whose tag starts with [PoiIndexReleases.TAG_PREFIX]
 * and that carries a `*.db.gz` asset (plus an optional `*.sha256` asset).
 */
data class PoiIndexRelease(
    val tag: String,
    /** Tag suffix after the prefix, e.g. `2026.12` (compared numerically). */
    val version: String,
    val assetName: String,
    val assetUrl: String?,
    val downloadUrl: String?,
    val sizeBytes: Long?,
    val sha256Url: String?
) {
    val url: String? get() = assetUrl ?: downloadUrl
}

/** Pure helpers for the POI-index release channel (unit-tested, no I/O). */
object PoiIndexReleases {

    const val TAG_PREFIX = "poi-fr-"
    const val DB_SUFFIX = ".db.gz"
    const val SHA_SUFFIX = ".sha256"

    /** Default endpoint: every release of the RadarWay repository (the index has its own tag prefix). */
    const val DEFAULT_RELEASES_URL =
        "https://api.github.com/repos/snassyyyVLR/RadarWay/releases?per_page=30"

    /**
     * Picks the newest release whose tag starts with [tagPrefix] and that has a `*.db.gz` asset
     * (preferring the one named exactly `radarway-poi-fr.db.gz`). Returns null when the payload is
     * not a JSON array or no matching release exists. Never throws.
     */
    fun pick(releasesJson: String, tagPrefix: String = TAG_PREFIX): PoiIndexRelease? {
        val array = try {
            JSONArray(releasesJson.trim())
        } catch (_: Exception) {
            return null
        }
        var best: PoiIndexRelease? = null
        for (i in 0 until array.length()) {
            val release = array.optJSONObject(i) ?: continue
            val tag = release.optString("tag_name").trim()
            if (!tag.startsWith(tagPrefix)) continue
            val assets = release.optJSONArray("assets") ?: continue
            var db: JSONObject? = null
            var dbName = ""
            var shaUrl: String? = null
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name").trim()
                when {
                    name.endsWith(SHA_SUFFIX) -> shaUrl = urlOf(asset)
                    name.endsWith(DB_SUFFIX) -> {
                        if (db == null || name == "radarway-poi-fr.db.gz") {
                            db = asset
                            dbName = name
                        }
                    }
                }
            }
            val asset = db ?: continue
            val candidate = PoiIndexRelease(
                tag = tag,
                version = tag.removePrefix(tagPrefix),
                assetName = dbName,
                assetUrl = clean(asset.optString("url")),
                downloadUrl = clean(asset.optString("browser_download_url")),
                sizeBytes = asset.optLong("size", -1L).let { if (it > 0L) it else null },
                sha256Url = shaUrl
            )
            if (best == null || versionNewer(candidate.version, best.version)) best = candidate
        }
        return best
    }

    /** True when [candidate] is a newer index version than [current] (`2026.12` > `2026.11`). */
    fun versionNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        version.trim().trimStart('v').split('.', '-').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }

    /** First 64-hex-digit token of a `sha256sum` text file, lower-case; null when none. */
    fun parseSha256(text: String): String? =
        Regex("\\b[0-9a-fA-F]{64}\\b").find(text)?.value?.lowercase()

    /** Lower-case hex SHA-256 of a file's bytes. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Constant-time-ish comparison of two hex digests (case-insensitive). */
    fun matches(expectedHex: String, actualHex: String): Boolean =
        expectedHex.trim().equals(actualHex.trim(), ignoreCase = true)

    private fun urlOf(asset: JSONObject): String? =
        clean(asset.optString("url")) ?: clean(asset.optString("browser_download_url"))

    private fun clean(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Owns the on-device POI index file: current status, download + verification of a published
 * [PoiIndexRelease], atomic swap, deletion.
 *
 * Files: `<filesDir>/poi/poi-index.db` (the live database, read-only for [SqlitePoiIndex]),
 * `<cacheDir>/poi/<asset>` (the downloaded archive, reused as-is for the checksum step) and
 * `<filesDir>/poi/poi-index.db.new` (the gunzipped candidate, validated before the swap).
 *
 * The previous database is kept until the candidate passes [SqlitePoiIndex.open] (schema +
 * categories check); a corrupt or truncated download leaves it untouched.
 */
class PoiIndexManager(
    private val filesDir: File,
    private val cacheDir: File,
    private val downloader: UpdateDownloader = UpdateDownloader(),
    private val getJson: suspend (url: String, token: String?) -> String = { url, token ->
        httpGetText(url, token)
    },
    /** Fetches a release asset (octet-stream, follows the redirect, drops auth on the signed hop). */
    private val getAssetText: suspend (url: String, token: String?) -> String = { url, token ->
        httpGetAssetText(url, token)
    }
) {

    private val _status = MutableStateFlow(PoiIndexStatus())
    val status: StateFlow<PoiIndexStatus> = _status.asStateFlow()

    private val _download = MutableStateFlow<PoiIndexDownloadState>(PoiIndexDownloadState.Idle)
    val download: StateFlow<PoiIndexDownloadState> = _download.asStateFlow()

    /** The live database file (`files/poi/poi-index.db`). */
    val dbFile: File get() = File(filesDir, SqlitePoiIndex.DB_RELATIVE_PATH)

    /** Reads [dbFile] and publishes its [PoiIndexStatus] (cheap: opens, reads meta, closes). */
    fun refreshStatus() {
        val index = SqlitePoiIndex.open(dbFile)
        if (index == null) {
            _status.value = PoiIndexStatus()
        } else {
            _status.value = index.status()
            index.close()
        }
    }

    /** Fetches the release list, picks the newest index release. Null on any failure. */
    suspend fun latestRelease(token: String? = null): PoiIndexRelease? = try {
        PoiIndexReleases.pick(getJson(PoiIndexReleases.DEFAULT_RELEASES_URL, token))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Resets the download state to [PoiIndexDownloadState.Idle] (e.g. after a message was shown). */
    fun clearDownloadState() {
        _download.value = PoiIndexDownloadState.Idle
    }

    /** Publishes a failure that happened before a download could start (e.g. no release found). */
    fun markFailed(message: String) {
        _download.value = PoiIndexDownloadState.Failed(message)
    }

    /**
     * Downloads [release] into the cache, verifies its SHA-256 when the release publishes one,
     * gunzips and validates the database, then swaps it in. Returns true on success; on failure
     * [download] becomes [PoiIndexDownloadState.Failed] and the current index is left untouched.
     */
    suspend fun downloadAndInstall(release: PoiIndexRelease, token: String? = null): Boolean {
        if (_download.value is PoiIndexDownloadState.Downloading) return false
        val url = release.url ?: run {
            _download.value = PoiIndexDownloadState.Failed("no download URL")
            return false
        }
        val workDir = File(cacheDir, "poi").apply { mkdirs() }
        val archive = File(workDir, release.assetName)
        _download.value = PoiIndexDownloadState.Downloading(0L, release.sizeBytes ?: -1L)
        return try {
            downloader.downloadTo(
                file = archive,
                url = url,
                token = token,
                expectedSizeBytes = release.sizeBytes ?: -1L,
                onProgress = { done, total ->
                    _download.value = PoiIndexDownloadState.Downloading(done, total)
                }
            )
            _download.value = PoiIndexDownloadState.Installing
            val expected = release.sha256Url?.let { shaUrl ->
                PoiIndexReleases.parseSha256(getAssetText(shaUrl, token))
            }
            if (expected != null) {
                val actual = PoiIndexReleases.sha256Hex(archive)
                if (!PoiIndexReleases.matches(expected, actual)) {
                    throw IOException("checksum mismatch")
                }
            }
            installFromArchive(archive)
            _download.value = PoiIndexDownloadState.Done(release.version)
            refreshStatus()
            true
        } catch (e: CancellationException) {
            _download.value = PoiIndexDownloadState.Idle
            throw e
        } catch (e: Exception) {
            _download.value = PoiIndexDownloadState.Failed(e.message ?: "download failed")
            false
        } finally {
            archive.delete()
        }
    }

    /** Deletes the live database (the app falls back to the remote search path). */
    fun deleteIndex(): Boolean {
        val file = dbFile
        val deleted = !file.exists() || file.delete()
        File(file.parentFile, file.name + ".new").delete()
        refreshStatus()
        return deleted
    }

    // -- internals --------------------------------------------------------------------------------

    /** Gunzip [archive] next to the live DB, validate it, then swap it into place. */
    private fun installFromArchive(archive: File) {
        val target = dbFile
        target.parentFile?.mkdirs()
        val candidate = File(target.parentFile, target.name + ".new")
        candidate.delete()
        GZIPInputStream(FileInputStream(archive)).use { input ->
            FileOutputStream(candidate).use { out -> input.copyTo(out, 64 * 1024) }
        }
        val probe = SqlitePoiIndex.open(candidate)
        if (probe == null) {
            candidate.delete()
            throw IOException("downloaded index is not readable")
        }
        probe.close()
        val backup = File(target.parentFile, target.name + ".old")
        backup.delete()
        if (target.exists() && !target.renameTo(backup)) {
            candidate.delete()
            throw IOException("cannot replace the current index")
        }
        if (!candidate.renameTo(target)) {
            candidate.copyTo(target, overwrite = true)
            candidate.delete()
        }
        backup.delete()
    }

    private companion object {
        /** Plain GitHub API JSON GET (the releases list endpoint rejects octet-stream with 415). */
        suspend fun httpGetText(url: String, token: String?): String = withContext(Dispatchers.IO) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "RadarWay (Android)")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            if (!token.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${token.trim()}")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                runCatching { connection.disconnect() }
            }
        }

        /**
         * GitHub release-asset GET: `Accept: application/octet-stream` answers 302 to a signed
         * storage URL that rejects an Authorization header — [UpdateDownloader.openWithRedirects]
         * follows the redirect and drops the token on the host change.
         */
        suspend fun httpGetAssetText(url: String, token: String?): String = withContext(Dispatchers.IO) {
            val connection = UpdateDownloader.openWithRedirects(url, token)
            try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                runCatching { connection.disconnect() }
            }
        }
    }
}
