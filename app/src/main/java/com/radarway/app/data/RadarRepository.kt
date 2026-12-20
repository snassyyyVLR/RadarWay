package com.radarway.app.data

import android.content.Context
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarDatasetMeta
import com.radarway.app.core.RadarImportSummary
import com.radarway.app.core.RadarKind
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Outcome of a dataset load or refresh.
 *
 * @property summary import counters plus the metadata of the dataset actually used.
 * @property radars parsed radars, in file order; empty when the dataset could not be read at all.
 * @property warnings human-readable diagnostics (missing asset, SHA-256 mismatch, skipped rows,
 *   fallback to bundled data...). Empty on a clean load.
 */
data class RadarLoadResult(
    val summary: RadarImportSummary,
    val radars: List<Radar>,
    val warnings: List<String>
) {
    val meta: RadarDatasetMeta get() = summary.meta
}

/**
 * Loads the official "radars fixes" dataset from three sources, in order of preference:
 *
 *  1. the on-disk cache written by [refreshFromNetwork] (`files/official-radars.csv` +
 *     `files/official-radars.meta.json`), only when its SHA-256 still matches its metadata;
 *  2. the bundled asset `assets/data/radars-fixes-france.csv` + `.meta.json`;
 *  3. the network (`refreshFromNetwork()`), which downloads the resource URL recorded in the
 *     metadata and atomically replaces the on-disk cache.
 *
 * Loading never throws: unreadable sources degrade to an empty result or to the bundled dataset,
 * with the reason recorded in [RadarLoadResult.warnings]. Only [refreshFromNetwork] throws
 * [IOException], and only on a failed or unusable download (the previous cache stays untouched).
 *
 * Results are parsed on [Dispatchers.IO] and memoised in memory (cleared by [clearMemoryCache]).
 */
class RadarRepository(private val context: Context) {

    private val mutex = Mutex()

    @Volatile
    private var cached: RadarLoadResult? = null

    /** Bundled dataset (assets), memoised in memory. Never throws. */
    suspend fun loadBundled(): RadarLoadResult {
        cached?.let { return it }
        return mutex.withLock {
            cached ?: withContext(Dispatchers.IO) { loadBundledInternal() }.also { cached = it }
        }
    }

    /**
     * Preferred entry point: verified on-disk cache when present, otherwise the bundled asset.
     * Never throws.
     */
    suspend fun load(): RadarLoadResult {
        cached?.let { return it }
        return mutex.withLock {
            cached ?: withContext(Dispatchers.IO) { loadCachedOrBundledInternal() }.also { cached = it }
        }
    }

    /**
     * Download the current dataset file, verify it, parse it and atomically replace the on-disk
     * cache. On success the in-memory cache is updated and the new result returned.
     *
     * @throws IOException when the URL is missing, the network fails, the server returns a
     *   non-2xx status, the payload is too large or contains no usable row. The previous cache and
     *   the in-memory cache are then left unchanged.
     */
    suspend fun refreshFromNetwork(): RadarLoadResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val warnings = ArrayList<String>()
            val bundledMeta = readBundledMeta(warnings)
            val diskMeta = readDiskMetaOrNull()
            val baseMeta = if (diskMeta != null && diskMeta.resourceUrl.isNotBlank()) diskMeta else bundledMeta

            val url = baseMeta.resourceUrl.trim()
            if (url.isEmpty()) {
                throw IOException("Rafraîchissement impossible : URL de la ressource absente des métadonnées.")
            }

            val bytes = download(url)
            verifySha256(bytes, baseMeta.sha256, "jeu de données téléchargé", warnings)

            val parsed = try {
                OfficialRadarParser.parseBytes(bytes)
            } catch (e: Exception) {
                throw IOException("Jeu de données téléchargé illisible : ${e.message ?: e.javaClass.simpleName}", e)
            }
            if (parsed.radars.isEmpty()) {
                throw IOException("Le fichier téléchargé ne contient aucun radar exploitable.")
            }
            if (parsed.skipped > 0) warnings += skippedWarning(parsed.skipped)

            val actualSha = sha256Hex(bytes)
            val fetchedAt = isoInstantNow()
            val contentChanged = baseMeta.sha256.isNotBlank() &&
                !baseMeta.sha256.trim().equals(actualSha, ignoreCase = true)
            // When the remote file differs from the known version, its dataset date is unknown:
            // record the fetch date as the freshness date instead of keeping a stale label.
            val newMeta = baseMeta.copy(
                bytes = bytes.size.toLong(),
                sha256 = actualSha,
                fetchedAt = fetchedAt,
                updated = if (contentChanged) fetchedAt else baseMeta.updated
            )

            writeCacheAtomically(bytes, newMeta)

            val result = resultOf(parsed, newMeta, warnings)
            cached = result
            result
        }
    }

    /** Nearest official radar within [maxMeters] of [at]; see [RadarMath.findNearest]. */
    fun findNearest(radars: List<Radar>, at: LatLon, maxMeters: Double): Radar? =
        RadarMath.findNearest(radars, at, maxMeters)

    /** Drop the in-memory result so the next [load]/[loadBundled] re-reads its source. */
    fun clearMemoryCache() {
        cached = null
    }

    // ---------------------------------------------------------------------------------------
    // Bundled asset
    // ---------------------------------------------------------------------------------------

    private fun loadBundledInternal(warnings: MutableList<String> = ArrayList()): RadarLoadResult {
        val meta = readBundledMeta(warnings)
        val bytes = readAssetBytes(ASSET_CSV)
        if (bytes == null) {
            warnings += "Jeu de données officiel absent des assets ($ASSET_CSV)."
            return failedResult(meta, warnings)
        }
        val actualSha = verifySha256(bytes, meta.sha256, "jeu de données embarqué", warnings)
        val effectiveMeta = if (meta.sha256.isBlank()) {
            meta.copy(sha256 = actualSha, bytes = bytes.size.toLong())
        } else {
            meta
        }
        return parseIntoResult(bytes, effectiveMeta, warnings)
    }

    private fun readBundledMeta(warnings: MutableList<String>): RadarDatasetMeta {
        val text = readAssetText(ASSET_META)
        if (text == null) {
            warnings += "Métadonnées du jeu de données absentes des assets ($ASSET_META) : vérification SHA-256 impossible."
            return RadarDatasetMeta()
        }
        val meta = RadarDatasetMetaCodec.parse(text)
        if (meta.sha256.isBlank()) {
            warnings += "Métadonnées sans empreinte SHA-256 ($ASSET_META)."
        }
        return meta
    }

    private fun readAssetBytes(path: String): ByteArray? = try {
        context.assets.open(path).use { it.readBytes() }
    } catch (e: IOException) {
        null
    }

    private fun readAssetText(path: String): String? = try {
        context.assets.open(path).use { it.readBytes() }.toString(Charsets.UTF_8)
    } catch (e: IOException) {
        null
    }

    // ---------------------------------------------------------------------------------------
    // On-disk cache
    // ---------------------------------------------------------------------------------------

    private fun loadCachedOrBundledInternal(): RadarLoadResult {
        val csvFile = File(context.filesDir, CACHE_CSV)
        if (!csvFile.isFile) return loadBundledInternal()

        val warnings = ArrayList<String>()
        val bytes = try {
            csvFile.readBytes()
        } catch (e: IOException) {
            null
        }
        if (bytes == null || bytes.isEmpty()) {
            warnings += "Cache local illisible : retour aux données embarquées."
            return loadBundledInternal(warnings)
        }
        val meta = readDiskMetaOrNull()
        if (meta == null) {
            warnings += "Métadonnées du cache local absentes ou illisibles : retour aux données embarquées."
            return loadBundledInternal(warnings)
        }
        val actualSha = sha256Hex(bytes)
        if (meta.sha256.isBlank() || !meta.sha256.trim().equals(actualSha, ignoreCase = true)) {
            warnings += "Cache local non vérifié (SHA-256 différent des métadonnées) : retour aux données embarquées."
            return loadBundledInternal(warnings)
        }
        val parsed = try {
            OfficialRadarParser.parseBytes(bytes)
        } catch (e: Exception) {
            warnings += "Cache local illisible : retour aux données embarquées."
            return loadBundledInternal(warnings)
        }
        if (parsed.radars.isEmpty()) {
            warnings += "Cache local sans radar exploitable : retour aux données embarquées."
            return loadBundledInternal(warnings)
        }
        if (parsed.skipped > 0) warnings += skippedWarning(parsed.skipped)
        return resultOf(parsed, meta, warnings)
    }

    private fun readDiskMetaOrNull(): RadarDatasetMeta? {
        val file = File(context.filesDir, CACHE_META)
        if (!file.isFile) return null
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return null
        }
        if (text.isBlank()) return null
        val meta = RadarDatasetMetaCodec.parse(text)
        return if (meta == RadarDatasetMeta()) null else meta
    }

    private fun writeCacheAtomically(csv: ByteArray, meta: RadarDatasetMeta) {
        val dir = context.filesDir
        if (!dir.isDirectory && !dir.mkdirs()) {
            throw IOException("Dossier de stockage interne indisponible : ${dir.absolutePath}")
        }
        val csvTarget = File(dir, CACHE_CSV)
        val metaTarget = File(dir, CACHE_META)
        val csvTemp = File(dir, "$CACHE_CSV.tmp")
        val metaTemp = File(dir, "$CACHE_META.tmp")
        try {
            writeSynced(csvTemp, csv)
            writeSynced(metaTemp, RadarDatasetMetaCodec.toJson(meta).toByteArray(Charsets.UTF_8))
            // CSV first: if the process dies between the two renames, the new CSV no longer matches
            // the old metadata checksum and the next load() falls back to the bundled dataset.
            replace(csvTemp, csvTarget)
            replace(metaTemp, metaTarget)
        } catch (e: IOException) {
            csvTemp.delete()
            metaTemp.delete()
            throw IOException("Écriture du cache local impossible : ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun writeSynced(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
    }

    private fun replace(temp: File, target: File) {
        if (temp.renameTo(target)) return
        if (target.exists() && target.delete() && temp.renameTo(target)) return
        FileOutputStream(target).use { out -> out.write(temp.readBytes()) }
        temp.delete()
    }

    // ---------------------------------------------------------------------------------------
    // Network
    // ---------------------------------------------------------------------------------------

    private fun download(url: String): ByteArray {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw IOException("URL du jeu de données invalide : $url", e)
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.useCaches = false
            connection.setRequestProperty("Accept", "text/csv,text/plain;q=0.9,*/*;q=0.5")
            connection.setRequestProperty("User-Agent", USER_AGENT)

            val status = try {
                connection.responseCode
            } catch (e: IOException) {
                throw networkFailure(e)
            }
            if (status !in 200..299) {
                throw IOException("Téléchargement refusé par le serveur (HTTP $status).")
            }

            val buffer = ByteArray(16 * 1024)
            val output = ByteArrayOutputStream()
            var total = 0L
            try {
                connection.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) {
                            throw DownloadTooLargeException(
                                "Fichier téléchargé trop volumineux (limite ${MAX_DOWNLOAD_BYTES / (1024 * 1024)} Mo)."
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } catch (e: DownloadTooLargeException) {
                throw e
            } catch (e: IOException) {
                throw networkFailure(e)
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun networkFailure(e: IOException): IOException = when (e) {
        is SocketTimeoutException ->
            IOException("Délai d'attente dépassé (${TIMEOUT_MS / 1000} s) lors du téléchargement du jeu de données.", e)
        is UnknownHostException ->
            IOException("Serveur introuvable : vérifiez la connexion réseau (${e.message ?: "hôte inconnu"}).", e)
        else ->
            IOException("Erreur réseau pendant le téléchargement du jeu de données : ${e.message ?: e.javaClass.simpleName}", e)
    }

    // ---------------------------------------------------------------------------------------
    // Shared helpers
    // ---------------------------------------------------------------------------------------

    private fun parseIntoResult(
        bytes: ByteArray,
        meta: RadarDatasetMeta,
        warnings: MutableList<String>
    ): RadarLoadResult {
        val parsed = try {
            OfficialRadarParser.parseBytes(bytes)
        } catch (e: Exception) {
            warnings += "Jeu de données officiel illisible : ${e.message ?: e.javaClass.simpleName}"
            return failedResult(meta, warnings)
        }
        if (parsed.skipped > 0) warnings += skippedWarning(parsed.skipped)
        return resultOf(parsed, meta, warnings)
    }

    private fun resultOf(
        parsed: RadarParseResult,
        meta: RadarDatasetMeta,
        warnings: List<String>
    ): RadarLoadResult = RadarLoadResult(
        summary = RadarImportSummary(
            totalRows = parsed.totalRows,
            parsed = parsed.radars.size,
            skipped = parsed.skipped,
            byKind = parsed.byKind,
            meta = meta
        ),
        radars = parsed.radars,
        warnings = warnings.toList()
    )

    private fun failedResult(meta: RadarDatasetMeta, warnings: List<String>): RadarLoadResult =
        RadarLoadResult(
            summary = RadarImportSummary(
                totalRows = 0,
                parsed = 0,
                skipped = 0,
                byKind = emptyByKind(),
                meta = meta
            ),
            radars = emptyList(),
            warnings = warnings.toList()
        )

    /**
     * Compute the SHA-256 of [bytes] and append a warning when it differs from [expected]
     * (blank [expected] skips the comparison). Returns the computed lower-case hex digest.
     */
    private fun verifySha256(
        bytes: ByteArray,
        expected: String,
        label: String,
        warnings: MutableList<String>
    ): String {
        val actual = sha256Hex(bytes)
        val exp = expected.trim().lowercase(Locale.ROOT)
        if (exp.isNotEmpty() && exp != actual) {
            warnings += "$label : empreinte SHA-256 différente des métadonnées (attendu $exp, calculé $actual)."
        }
        return actual
    }

    private fun skippedWarning(skipped: Int): String =
        "$skipped ligne(s) du fichier officiel n'ont pas pu être interprétées."

    private class DownloadTooLargeException(message: String) : IOException(message)

    companion object {
        const val ASSET_CSV: String = "data/radars-fixes-france.csv"
        const val ASSET_META: String = "data/radars-fixes-france.meta.json"
        const val CACHE_CSV: String = "official-radars.csv"
        const val CACHE_META: String = "official-radars.meta.json"

        private const val TIMEOUT_MS = 15_000
        private const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024
        private const val USER_AGENT = "RadarWay/0.1 (Android)"

        private fun emptyByKind(): Map<RadarKind, Int> {
            val counts = LinkedHashMap<RadarKind, Int>(RadarKind.entries.size)
            for (kind in RadarKind.entries) counts[kind] = 0
            return counts
        }

        /** Current UTC time as `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'` (same shape as `fetchedAt` in the meta). */
        fun isoInstantNow(): String = formatIsoInstant(System.currentTimeMillis())

        internal fun formatIsoInstant(epochMillis: Long): String {
            val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
            format.timeZone = TimeZone.getTimeZone("UTC")
            return format.format(Date(epochMillis))
        }
    }
}
