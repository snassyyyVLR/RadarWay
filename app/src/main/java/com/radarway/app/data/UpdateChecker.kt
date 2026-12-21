package com.radarway.app.data

import com.radarway.app.nav.Http
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Latest published release found by [UpdateChecker]. */
data class UpdateInfo(
    val version: String,          // tag with any leading 'v' stripped, e.g. "0.10" or "0.9-hotfix-2"
    val name: String?,            // release title
    val notes: String?,           // release body, trimmed, max ~400 chars
    val pageUrl: String?,         // html_url
    val apkUrl: String?           // first .apk asset's browser_download_url, or null
)

/**
 * Checks a release endpoint for a newer RadarWay build.
 *
 * Two JSON shapes are accepted:
 *  - the GitHub "latest release" API response (`tag_name`, `name`, `body`, `html_url`, `assets`),
 *    where the APK asset prefers an `-arm64-v8a` build, then a `universal` (or any) `.apk`;
 *  - a simple custom manifest (`version`, `name`, `notes`, `url`, `apk_url`).
 *
 * Private repositories: pass a GitHub token to [check] (fine-grained PAT with read-only
 * "Contents" access to the repo, or a classic token); it is sent as `Authorization: Bearer …`
 * and never logged. The token is user-provided at runtime (Settings) and stored only in the
 * app's private settings store — never compiled into the APK.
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
         * Parses either accepted JSON shape into [UpdateInfo], or null when the payload is not
         * valid JSON or carries no usable version string. Never throws.
         */
        fun parse(json: String): UpdateInfo? {
            val root = try {
                JSONObject(json.trim())
            } catch (e: Exception) {
                return null
            }

            // (a) GitHub "latest release" API response.
            val tag = stripLeadingV(string(root, "tag_name"))
            if (isUsableVersion(tag)) {
                return UpdateInfo(
                    version = tag!!,
                    name = cleanText(string(root, "name")),
                    notes = cleanNotes(string(root, "body")),
                    pageUrl = cleanText(string(root, "html_url")),
                    apkUrl = pickApkUrl(root.optJSONArray("assets"))
                )
            }

            // (b) Simple custom JSON manifest.
            val manifestVersion = stripLeadingV(string(root, "version"))
            if (isUsableVersion(manifestVersion)) {
                return UpdateInfo(
                    version = manifestVersion!!,
                    name = cleanText(string(root, "name")),
                    notes = cleanNotes(string(root, "notes")),
                    pageUrl = cleanText(string(root, "url")),
                    apkUrl = cleanText(string(root, "apk_url"))
                )
            }

            return null
        }

        /** First `-arm64-v8a` APK, else first `universal` (or any) APK, else null. */
        private fun pickApkUrl(assets: JSONArray?): String? {
            if (assets == null) return null
            var arm64: String? = null
            var universal: String? = null
            var any: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = string(asset, "name")?.trim().orEmpty()
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val url = cleanText(string(asset, "browser_download_url")) ?: continue
                val lower = name.lowercase()
                when {
                    "arm64-v8a" in lower -> if (arm64 == null) arm64 = url
                    "universal" in lower -> if (universal == null) universal = url
                    any == null -> any = url
                }
            }
            return arm64 ?: universal ?: any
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
    headers["User-Agent"] = "RadarWay/0.10 (Android)"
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
