package com.radarway.app.data

import com.radarway.app.nav.Http
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One downloadable `.apk` asset of a release. */
data class UpdateAsset(
    val name: String,
    /** GitHub API asset URL (authenticated download with `Accept: application/octet-stream`). */
    val apiUrl: String?,
    /** Browser download URL (works for public repositories). */
    val browserUrl: String?,
    val sizeBytes: Long? = null
) {
    /** URL to download from: the API asset URL when present, else the browser URL. */
    val downloadUrl: String? get() = apiUrl ?: browserUrl
}

/** Latest published release found by [UpdateChecker]. */
data class UpdateInfo(
    val version: String,          // tag with any leading 'v' stripped, e.g. "0.10" or "0.9-hotfix-2"
    val name: String?,            // release title
    val notes: String?,           // release body, trimmed, max ~400 chars
    val pageUrl: String?,         // html_url
    val apkUrl: String?,          // first .apk asset's browser_download_url, or null
    val apkAssets: List<UpdateAsset> = emptyList()
) {
    /**
     * Picks the best APK asset for the device: the first per-ABI build matching an entry of
     * [supportedAbis] (in preference order, as `Build.SUPPORTED_ABIS` returns them), then the
     * `universal` APK, then any other APK. Null when the release has no APK asset.
     *
     * A release carries both editions: the full build (`RadarWay-<v>-<abi>.apk`) and the
     * France-legal edition (`RadarWay-<v>-legal-<abi>.apk`). With [legal] = true only assets whose
     * name contains `-legal-` are considered, otherwise legal assets are excluded — an edition
     * never offers the other edition's APK. Null when the release has no asset of that edition.
     */
    fun pickApk(supportedAbis: List<String>, legal: Boolean = false): UpdateAsset? {
        val pool = apkAssets.filter { "-legal-" in it.name.lowercase() == legal }
        if (pool.isEmpty()) return null
        for (abi in supportedAbis) {
            val needle = abi.trim().lowercase()
            if (needle.isEmpty()) continue
            pool.firstOrNull { it.name.lowercase().contains(needle) }?.let { return it }
        }
        pool.firstOrNull { "universal" in it.name.lowercase() }?.let { return it }
        return pool.firstOrNull()
    }

    /** Direct download URL of the best APK for [supportedAbis], or null when there is none. */
    fun apkDownloadUrl(supportedAbis: List<String>, legal: Boolean = false): String? =
        pickApk(supportedAbis, legal)?.downloadUrl
}

/**
 * Checks a release endpoint for a newer RadarWay build.
 *
 * Two JSON shapes are accepted:
 *  - the GitHub "latest release" API response (`tag_name`, `name`, `body`, `html_url`, `assets`),
 *    where every `.apk` asset is kept (name, API asset `url`, `browser_download_url`, `size`) so
 *    the app can download the right ABI directly;
 *  - a simple custom manifest (`version`, `name`, `notes`, `url`, `apk_url`).
 *
 * Private repositories: pass a GitHub token to [check] (fine-grained PAT with read-only
 * "Contents" access to the repo, or a classic token); it is sent as `Authorization: Bearer …`
 * and never logged. The APK is downloaded from the API asset URL with the same token
 * (see [UpdateDownloader]). [UpdateInfo.apkUrl] (the browser_download_url) needs a logged-in
 * browser for a private repo, so the in-app downloader prefers [UpdateAsset.apiUrl].
 *
 * [fetch] / [authorizedFetch] are injectable so unit tests never touch the network.
 */
class UpdateChecker(
    private val authorizedFetch: suspend (url: String, token: String?) -> String = { url, token ->
        updateHttpGet(url, token)
    },
    private val fetch: suspend (url: String) -> String = { url -> updateHttpGet(url, null) }
) {
    /**
     * Fetches [url] and returns the newest release newer than [currentVersion]; null when up to
     * date / unreachable / unparseable. Never throws except cancellation.
     *
     * [currentVersion] may carry a leading `v` or a `-dev` suffix (e.g. `"0.9-dev"`); both are
     * ignored by the comparison. Only a strictly newer release is returned.
     *
     * @param token optional GitHub token for a private repository; blank/null = anonymous request.
     */
    suspend fun check(url: String, currentVersion: String, token: String? = null): UpdateInfo? {
        val body = try {
            val trimmedToken = token?.trim()
            if (trimmedToken.isNullOrEmpty()) fetch(url) else authorizedFetch(url, trimmedToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val info = parse(body) ?: return null
        return if (VersionMath.isNewer(info.version, currentVersion)) info else null
    }

    companion object {
        /** Maximum length of [UpdateInfo.notes]; longer bodies are truncated with an ellipsis. */
        const val MAX_NOTES_CHARS = 400

        /**
         * Parses any accepted JSON shape into [UpdateInfo], or null when the payload is not
         * valid JSON or carries no usable version string. Never throws.
         *
         * Accepted shapes: a GitHub "latest release" object, a GitHub "list releases" array
         * (app releases are picked by version; data releases such as `poi-fr-…` are skipped), or
         * the simple custom manifest.
         */
        fun parse(json: String): UpdateInfo? {
            val text = json.trim()
            if (text.startsWith("[")) return parseReleaseList(text)

            val root = try {
                JSONObject(text)
            } catch (e: Exception) {
                return null
            }

            // (a) GitHub "latest release" API response.
            val tag = stripLeadingV(string(root, "tag_name"))
            if (isUsableVersion(tag)) return githubReleaseInfo(root, tag!!)

            // (b) Simple custom JSON manifest.
            val manifestVersion = stripLeadingV(string(root, "version"))
            if (isUsableVersion(manifestVersion)) {
                val apkUrl = cleanText(string(root, "apk_url"))
                val assets = if (apkUrl != null) {
                    listOf(
                        UpdateAsset(
                            name = apkUrl.substringAfterLast('/').substringBefore('?').ifBlank { "RadarWay.apk" },
                            apiUrl = null,
                            browserUrl = apkUrl
                        )
                    )
                } else {
                    emptyList()
                }
                return UpdateInfo(
                    version = manifestVersion!!,
                    name = cleanText(string(root, "name")),
                    notes = cleanNotes(string(root, "notes")),
                    pageUrl = cleanText(string(root, "url")),
                    apkUrl = apkUrl,
                    apkAssets = assets
                )
            }

            return null
        }

        /**
         * GitHub "list releases" payload (`GET /repos/{owner}/{repo}/releases`): returns the
         * highest-versioned release whose tag is an app version (`v0.17-hotfix-2`, `0.18`, …).
         * The repository also publishes data releases under other tag prefixes (`poi-fr-…` for
         * the POI index) — those, drafts and pre-releases are skipped, so a newer data release
         * never shadows an app update.
         */
        private fun parseReleaseList(json: String): UpdateInfo? {
            val array = try {
                JSONArray(json)
            } catch (e: Exception) {
                return null
            }
            var best: UpdateInfo? = null
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) continue
                val tag = stripLeadingV(string(obj, "tag_name")) ?: continue
                if (!looksLikeAppVersion(tag)) continue
                val info = githubReleaseInfo(obj, tag)
                if (best == null || VersionMath.compare(info.version, best.version) > 0) best = info
            }
            return best
        }

        /** GitHub release object -> [UpdateInfo] for an already extracted [tag]. */
        private fun githubReleaseInfo(root: JSONObject, tag: String): UpdateInfo {
            val assets = parseAssets(root.optJSONArray("assets"))
            return UpdateInfo(
                version = tag,
                name = cleanText(string(root, "name")),
                notes = cleanNotes(string(root, "body")),
                pageUrl = cleanText(string(root, "html_url")),
                apkUrl = pickApkUrl(assets),
                apkAssets = assets
            )
        }

        /** App version tags start with a digit once the optional `v` is stripped (`0.17`, `1.0`). */
        private fun looksLikeAppVersion(tag: String?): Boolean =
            !tag.isNullOrEmpty() && tag[0].isDigit()

        /** Every `.apk` asset of a GitHub release, with its API URL, browser URL and size. */
        private fun parseAssets(assets: JSONArray?): List<UpdateAsset> {
            if (assets == null) return emptyList()
            val out = ArrayList<UpdateAsset>()
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = string(asset, "name")?.trim().orEmpty()
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val browser = cleanText(string(asset, "browser_download_url"))
                val api = cleanText(string(asset, "url"))
                if (browser == null && api == null) continue
                val size = asset.optLong("size", -1L).let { if (it > 0L) it else null }
                out += UpdateAsset(name = name, apiUrl = api, browserUrl = browser, sizeBytes = size)
            }
            return out
        }

        /**
         * Legacy preference used for [UpdateInfo.apkUrl]: the first `-arm64-v8a` APK, else the
         * first `universal` (or any) APK, else null.
         */
        private fun pickApkUrl(assets: List<UpdateAsset>): String? {
            val arm64 = assets.firstOrNull { "arm64-v8a" in it.name.lowercase() }
            val universal = assets.firstOrNull { "universal" in it.name.lowercase() }
            return (arm64 ?: universal ?: assets.firstOrNull())?.let { it.browserUrl ?: it.apiUrl }
        }

        /**
         * Reads a nullable string field. `JSONObject.optString` turns an explicit JSON `null`
         * into the literal string `"null"`, so key presence and [JSONObject.NULL] are checked
         * first; non-string values yield null.
         */
        private fun string(obj: JSONObject, key: String): String? {
            if (!obj.has(key) || obj.isNull(key)) return null
            return obj.opt(key) as? String
        }

        private fun stripLeadingV(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return null
            return if (text.length > 1 && (text[0] == 'v' || text[0] == 'V') && text[1].isDigit()) {
                text.substring(1)
            } else {
                text
            }
        }

        private fun isUsableVersion(version: String?): Boolean =
            !version.isNullOrBlank() && version.any { it.isDigit() }

        private fun cleanText(raw: String?): String? =
            raw?.trim()?.takeIf { it.isNotEmpty() }

        private fun cleanNotes(raw: String?): String? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return null
            if (text.length <= MAX_NOTES_CHARS) return text
            return text.take(MAX_NOTES_CHARS - 1).trimEnd() + "…"
        }
    }
}

/** GET [url] with the GitHub-friendly headers; adds `Authorization: Bearer <token>` when present. */
private suspend fun updateHttpGet(url: String, token: String?): String = withContext(Dispatchers.IO) {
    val headers = LinkedHashMap<String, String>()
    headers["User-Agent"] = "RadarWay/0.12 (Android)"
    headers["Accept"] = "application/vnd.github+json"
    if (!token.isNullOrBlank()) headers["Authorization"] = "Bearer ${token.trim()}"
    Http.get(url, headers)
}

/** Pure version comparison helpers (JVM-testable). */
object VersionMath {
    private val HOTFIX_REGEX = Regex("""hotfix-(\d+)""")

    /**
     * Compare dotted numeric versions with optional `-hotfix-N` suffix: `"0.10" > "0.9"`,
     * `"0.9-hotfix-1" > "0.9"`, `"0.9-hotfix-2" > "0.9-hotfix-1"`,
     * `"1.0" > "0.9-hotfix-5"`. Returns negative/zero/positive.
     *
     * Ignores a leading `'v'`, a `-dev` suffix and any other suffix text, tolerates missing
     * parts (`"0.10"` vs `"0.10.0"` = 0).
     */
    fun compare(a: String, b: String): Int {
        val parsedA = parse(a)
        val parsedB = parse(b)
        val count = maxOf(parsedA.numbers.size, parsedB.numbers.size)
        for (i in 0 until count) {
            val diff = parsedA.numbers.getOrElse(i) { 0 }.compareTo(parsedB.numbers.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return parsedA.hotfix.compareTo(parsedB.hotfix)
    }

    fun isNewer(candidate: String, current: String): Boolean = compare(candidate, current) > 0

    private data class Parsed(val numbers: List<Int>, val hotfix: Int)

    private fun parse(raw: String): Parsed {
        var text = raw.trim().lowercase()
        if (text.startsWith("v")) text = text.substring(1)
        val devIndex = text.indexOf("-dev")
        if (devIndex >= 0) text = text.substring(0, devIndex)
        val base = text.substringBefore('-')
        val suffix = text.substringAfter('-', "")
        val numbers = base.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }.let { if (it.isEmpty()) listOf(0) else it }
        val hotfix = HOTFIX_REGEX.find(suffix)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        return Parsed(numbers, hotfix)
    }
}
