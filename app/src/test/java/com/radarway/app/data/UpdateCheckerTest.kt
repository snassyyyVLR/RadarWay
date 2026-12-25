package com.radarway.app.data

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Pure JVM tests for [VersionMath], [UpdateChecker.parse] and [UpdateChecker.check]: no network,
 * the fetch lambda is injected in every check test.
 */
class UpdateCheckerTest {

    private val githubJson = """
        {
          "tag_name": "v0.10",
          "name": "RadarWay 0.10",
          "body": "  Night map, lane hints, and a new update checker.\n",
          "html_url": "https://github.com/example/radarway/releases/tag/v0.10",
          "assets": [
            {"name": "RadarWay-dev-0.10.aab", "browser_download_url": "https://example.com/RadarWay-dev-0.10.aab"},
            {"name": "RadarWay-dev-0.10.apk", "browser_download_url": "https://example.com/RadarWay-dev-0.10.apk"},
            {"name": "RadarWay-dev-0.10-arm64-v8a.apk", "browser_download_url": "https://example.com/RadarWay-dev-0.10-arm64-v8a.apk"}
          ]
        }
    """.trimIndent()

    private val manifestJson = """
        {
          "version": "0.10",
          "name": "RadarWay 0.10",
          "notes": "Night map and update checker.",
          "url": "https://example.com/radarway/0.10",
          "apk_url": "https://example.com/RadarWay-dev-0.10.apk"
        }
    """.trimIndent()

    // --- VersionMath.compare -------------------------------------------------------------

    @Test
    fun compare_numericPartsAreComparedAsNumbers() {
        assertTrue(VersionMath.compare("0.10", "0.9") > 0)
        assertTrue(VersionMath.compare("0.9", "0.10") < 0)
        assertEquals(0, VersionMath.compare("0.10", "0.10"))
        assertTrue(VersionMath.compare("1.0", "0.10") > 0)
        assertTrue(VersionMath.compare("0.9.1", "0.9") > 0)
    }

    @Test
    fun compare_missingPartsCountAsZero() {
        assertEquals(0, VersionMath.compare("0.10", "0.10.0"))
        assertEquals(0, VersionMath.compare("0.10.0", "0.10"))
        assertTrue(VersionMath.compare("0.10.1", "0.10") > 0)
    }

    @Test
    fun compare_hotfixOrdering() {
        assertTrue(VersionMath.compare("0.9-hotfix-1", "0.9") > 0)
        assertTrue(VersionMath.compare("0.9-hotfix-2", "0.9-hotfix-1") > 0)
        assertTrue(VersionMath.compare("0.9-hotfix-1", "0.9-hotfix-2") < 0)
        assertEquals(0, VersionMath.compare("0.9-hotfix-2", "0.9-hotfix-2"))
        assertTrue(VersionMath.compare("0.10", "0.9-hotfix-5") > 0)
        assertTrue(VersionMath.compare("1.0", "0.9-hotfix-5") > 0)
        assertTrue(VersionMath.compare("0.9-hotfix-5", "1.0") < 0)
    }

    @Test
    fun compare_ignoresLeadingVPrefix() {
        assertEquals(0, VersionMath.compare("v0.10", "0.10"))
        assertEquals(0, VersionMath.compare("0.10", "V0.10"))
        assertTrue(VersionMath.compare("v0.10", "v0.9") > 0)
        assertTrue(VersionMath.compare("v0.9-hotfix-2", "v0.9-hotfix-1") > 0)
        assertTrue(VersionMath.isNewer("v0.10", "v0.9"))
    }

    @Test
    fun compare_ignoresDevAndOtherSuffixText() {
        assertEquals(0, VersionMath.compare("0.9", "0.9-dev"))
        assertEquals(0, VersionMath.compare("0.9-dev", "0.9"))
        assertFalse(VersionMath.isNewer("0.9", "0.9-dev"))
        assertTrue(VersionMath.isNewer("0.10", "0.9-dev"))
        assertTrue(VersionMath.isNewer("0.9-hotfix-1", "0.9-dev"))
        assertEquals(0, VersionMath.compare("0.9-rc1", "0.9"))
        assertEquals(0, VersionMath.compare("0.10-beta", "0.10.0"))
    }

    @Test
    fun isNewer_returnsFalseForEqualOrOlder() {
        assertTrue(VersionMath.isNewer("0.10", "0.9"))
        assertFalse(VersionMath.isNewer("0.9", "0.9"))
        assertFalse(VersionMath.isNewer("0.9", "0.10"))
        assertFalse(VersionMath.isNewer("0.9-hotfix-1", "0.9-hotfix-1"))
    }

    // --- UpdateChecker.parse -------------------------------------------------------------

    @Test
    fun parse_githubJson_stripsVAndPrefersArm64Apk() {
        val info = UpdateChecker.parse(githubJson)
        assertNotNull(info)
        assertEquals("0.10", info!!.version)
        assertEquals("RadarWay 0.10", info.name)
        assertEquals("Night map, lane hints, and a new update checker.", info.notes)
        assertEquals("https://github.com/example/radarway/releases/tag/v0.10", info.pageUrl)
        assertEquals("https://example.com/RadarWay-dev-0.10-arm64-v8a.apk", info.apkUrl)
    }

    @Test
    fun parse_githubJson_prefersUniversalOverOtherAbisAndFallsBackToAnyApk() {
        val universal = """
            {
              "tag_name": "0.10",
              "assets": [
                {"name": "RadarWay-0.10-armeabi-v7a.apk", "browser_download_url": "https://example.com/v7a.apk"},
                {"name": "RadarWay-0.10-universal.apk", "browser_download_url": "https://example.com/universal.apk"}
              ]
            }
        """.trimIndent()
        assertEquals("https://example.com/universal.apk", UpdateChecker.parse(universal)!!.apkUrl)

        val anyApk = """
            {
              "tag_name": "0.10",
              "assets": [
                {"name": "RadarWay-0.10.aab", "browser_download_url": "https://example.com/app.aab"},
                {"name": "RadarWay-0.10-armeabi-v7a.apk", "browser_download_url": "https://example.com/v7a.apk"}
              ]
            }
        """.trimIndent()
        assertEquals("https://example.com/v7a.apk", UpdateChecker.parse(anyApk)!!.apkUrl)
    }

    @Test
    fun parse_githubJson_nullApkWhenNoApkAsset() {
        val noAssets = """{"tag_name":"v0.11","name":"Next","body":"Notes","html_url":"https://example.com/r"}"""
        val info = UpdateChecker.parse(noAssets)!!
        assertEquals("0.11", info.version)
        assertEquals("Next", info.name)
        assertNull(info.apkUrl)

        val onlyAab = """
            {"tag_name":"v0.11","assets":[{"name":"RadarWay.aab","browser_download_url":"https://example.com/a.aab"}]}
        """.trimIndent()
        assertNull(UpdateChecker.parse(onlyAab)!!.apkUrl)
    }

    @Test
    fun parse_githubJson_keepsHotfixTagAndTrimsNotesToMaxLength() {
        val longBody = "x".repeat(1000)
        val json = """{"tag_name":"v0.9-hotfix-2","name":"Hotfix","body":"$longBody","html_url":"https://example.com"}"""
        val info = UpdateChecker.parse(json)!!
        assertEquals("0.9-hotfix-2", info.version)
        assertNotNull(info.notes)
        assertTrue(info.notes!!.length <= UpdateChecker.MAX_NOTES_CHARS)
        assertTrue(info.notes!!.endsWith("…"))
    }

    @Test
    fun parse_githubJson_explicitNullFieldsAreNullNotTheStringNull() {
        val json = """{"tag_name":"v0.10","name":null,"body":null,"html_url":null,"assets":null}"""
        val info = UpdateChecker.parse(json)!!
        assertEquals("0.10", info.version)
        assertNull(info.name)
        assertNull(info.notes)
        assertNull(info.pageUrl)
        assertNull(info.apkUrl)
    }

    @Test
    fun parse_customManifest() {
        val info = UpdateChecker.parse(manifestJson)!!
        assertEquals("0.10", info.version)
        assertEquals("RadarWay 0.10", info.name)
        assertEquals("Night map and update checker.", info.notes)
        assertEquals("https://example.com/radarway/0.10", info.pageUrl)
        assertEquals("https://example.com/RadarWay-dev-0.10.apk", info.apkUrl)

        val vPrefixed = """{"version":"v0.9-hotfix-1","name":"Fix","notes":"  trimmed  ","url":"u","apk_url":"a"}"""
        val prefixed = UpdateChecker.parse(vPrefixed)!!
        assertEquals("0.9-hotfix-1", prefixed.version)
        assertEquals("trimmed", prefixed.notes)
    }

    @Test
    fun parse_garbageAndUnknownShapesReturnNull() {
        assertNull(UpdateChecker.parse("not json at all"))
        assertNull(UpdateChecker.parse(""))
        assertNull(UpdateChecker.parse("[]"))
        assertNull(UpdateChecker.parse("{}"))
        assertNull(UpdateChecker.parse("""{"foo":"bar"}"""))
        assertNull(UpdateChecker.parse("""{"tag_name":null,"version":null}"""))
        assertNull(UpdateChecker.parse("""{"tag_name":123,"version":true}"""))
    }

    // --- UpdateChecker.check -------------------------------------------------------------

    @Test
    fun check_newerRelease_returnsInfoAndPassesUrlToFetch() = runBlocking {
        var requested: String? = null
        val checker = UpdateChecker { url ->
            requested = url
            githubJson
        }
        val info = checker.check("https://api.github.com/repos/example/radarway/releases/latest", "0.9-dev")
        assertEquals("https://api.github.com/repos/example/radarway/releases/latest", requested)
        assertNotNull(info)
        assertEquals("0.10", info!!.version)
        assertEquals("https://example.com/RadarWay-dev-0.10-arm64-v8a.apk", info.apkUrl)
    }

    @Test
    fun check_customManifestNewer_returnsInfo() = runBlocking {
        val checker = UpdateChecker { manifestJson }
        val info = checker.check("https://example.com/latest.json", "0.9")
        assertNotNull(info)
        assertEquals("0.10", info!!.version)
        assertEquals("https://example.com/RadarWay-dev-0.10.apk", info.apkUrl)
    }

    @Test
    fun check_hotfixOverSameBaseIsNewer() = runBlocking {
        val json = """{"tag_name":"v0.9-hotfix-1","name":"Hotfix 1","body":"Fixes","html_url":"https://example.com"}"""
        val checker = UpdateChecker { json }
        val info = checker.check("https://example.com/latest.json", "0.9-dev")
        assertNotNull(info)
        assertEquals("0.9-hotfix-1", info!!.version)
    }

    @Test
    fun check_currentEqualsLatest_returnsNull() = runBlocking {
        val checker = UpdateChecker { githubJson }
        assertNull(checker.check("https://example.com/latest.json", "0.10-dev"))
        assertNull(checker.check("https://example.com/latest.json", "v0.10"))
    }

    @Test
    fun check_olderReleaseThanCurrent_returnsNull() = runBlocking {
        val checker = UpdateChecker { githubJson }
        assertNull(checker.check("https://example.com/latest.json", "0.11-dev"))
        assertNull(checker.check("https://example.com/latest.json", "1.0"))
    }

    @Test
    fun check_garbageOrUnknownJson_returnsNull() = runBlocking {
        assertNull(UpdateChecker { "<html>error</html>" }.check("https://example.com/latest.json", "0.9"))
        assertNull(UpdateChecker { "{}" }.check("https://example.com/latest.json", "0.9"))
    }

    @Test
    fun check_fetchThrows_returnsNull() = runBlocking {
        val offline = UpdateChecker { throw IOException("offline") }
        assertNull(offline.check("https://example.com/latest.json", "0.9"))
    }

    @Test
    fun check_rethrowsCancellation() = runBlocking {
        val cancelled = UpdateChecker { throw CancellationException("cancelled") }
        try {
            cancelled.check("https://example.com/latest.json", "0.9")
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            // Expected: cancellation is propagated, not swallowed as a failed check.
        }
    }

    @Test
    fun check_withToken_usesAuthorizedFetchAndPassesTheToken() = runBlocking {
        var capturedToken: String? = "unset"
        var anonymousCalls = 0
        val githubJson = """{"tag_name":"v0.10","name":"RadarWay 0.10","body":null,"html_url":"https://example.com/r","assets":[]}"""
        val checker = UpdateChecker(
            fetch = { anonymousCalls++; githubJson },
            authorizedFetch = { _, token -> capturedToken = token; githubJson }
        )
        val info = checker.check("https://api.github.com/repos/x/y/releases/latest", "0.9-dev", token = "  ghp_secret  ")
        assertNotNull(info)
        assertEquals("0.10", info!!.version)
        assertEquals("ghp_secret", capturedToken) // trimmed, forwarded to the authorized request
        assertEquals(0, anonymousCalls)
    }

    @Test
    fun check_blankOrNullToken_usesAnonymousFetch() = runBlocking {
        var anonymousCalls = 0
        var authorizedCalls = 0
        val githubJson = """{"tag_name":"v0.10","name":"RadarWay 0.10","body":null,"html_url":"https://example.com/r","assets":[]}"""
        val checker = UpdateChecker(
            fetch = { anonymousCalls++; githubJson },
            authorizedFetch = { _, _ -> authorizedCalls++; githubJson }
        )
        assertNotNull(checker.check("https://example.com/latest.json", "0.9"))
        assertNotNull(checker.check("https://example.com/latest.json", "0.9", token = "   "))
        assertEquals(2, anonymousCalls)
        assertEquals(0, authorizedCalls)
    }

    // --- In-app download metadata (apkAssets / pickApk) -----------------------------------

    private val releaseWithAssets = """
        {
          "tag_name": "v0.11",
          "name": "RadarWay 0.11",
          "html_url": "https://github.com/example/radarway/releases/tag/v0.11",
          "assets": [
            {"name": "RadarWay-0.11-arm64-v8a.apk", "url": "https://api.github.com/repos/example/radarway/releases/assets/11",
             "browser_download_url": "https://github.com/example/radarway/releases/download/v0.11/RadarWay-0.11-arm64-v8a.apk",
             "size": 15800827},
            {"name": "RadarWay-0.11-armeabi-v7a.apk", "url": "https://api.github.com/repos/example/radarway/releases/assets/12",
             "browser_download_url": "https://github.com/example/radarway/releases/download/v0.11/RadarWay-0.11-armeabi-v7a.apk",
             "size": 12375221},
            {"name": "RadarWay-0.11-x86_64.apk", "url": "https://api.github.com/repos/example/radarway/releases/assets/13",
             "browser_download_url": "https://github.com/example/radarway/releases/download/v0.11/RadarWay-0.11-x86_64.apk",
             "size": 16387027},
            {"name": "RadarWay-0.11-universal.apk", "url": "https://api.github.com/repos/example/radarway/releases/assets/14",
             "browser_download_url": "https://github.com/example/radarway/releases/download/v0.11/RadarWay-0.11-universal.apk",
             "size": 52662710},
            {"name": "RadarWay-dev-0.11.apk", "url": "https://api.github.com/repos/example/radarway/releases/assets/15",
             "browser_download_url": "https://github.com/example/radarway/releases/download/v0.11/RadarWay-dev-0.11.apk",
             "size": 73220098},
            {"name": "checksums.txt", "url": "https://api.github.com/repos/example/radarway/releases/assets/16",
             "browser_download_url": "https://example.com/checksums.txt", "size": 100}
          ]
        }
    """.trimIndent()

    @Test
    fun parse_githubJson_keepsEveryApkAssetWithApiUrlAndSize() {
        val info = UpdateChecker.parse(releaseWithAssets)!!
        assertEquals(5, info.apkAssets.size)
        assertTrue(info.apkAssets.none { it.name == "checksums.txt" })
        val arm64 = info.apkAssets.first { "arm64-v8a" in it.name }
        assertEquals(
            "https://api.github.com/repos/example/radarway/releases/assets/11",
            arm64.apiUrl
        )
        assertEquals(15800827L, arm64.sizeBytes)
        // The API asset URL is preferred for the authenticated download.
        assertEquals(arm64.apiUrl, arm64.downloadUrl)
    }

    @Test
    fun pickApk_matchesTheDeviceAbiAndFallsBackToUniversalThenAny() {
        val info = UpdateChecker.parse(releaseWithAssets)!!
        assertTrue(info.pickApk(listOf("arm64-v8a", "armeabi-v7a"))!!.name.endsWith("arm64-v8a.apk"))
        assertTrue(info.pickApk(listOf("armeabi-v7a", "armeabi"))!!.name.endsWith("armeabi-v7a.apk"))
        assertTrue(info.pickApk(listOf("x86_64"))!!.name.endsWith("x86_64.apk"))
        // No matching per-ABI build: the universal APK wins over the other splits.
        assertTrue(info.pickApk(listOf("mips"))!!.name.endsWith("universal.apk"))
        // Empty list: universal, then any APK.
        assertTrue(info.pickApk(emptyList())!!.name.endsWith("universal.apk"))
        // Only non-matching APKs: the first APK asset is the last resort.
        val onlyArm64 = """{"tag_name":"0.12","assets":[{"name":"RadarWay-0.12-arm64-v8a.apk","url":"https://api.github.com/x/1"}]}"""
        assertEquals("RadarWay-0.12-arm64-v8a.apk", UpdateChecker.parse(onlyArm64)!!.pickApk(listOf("mips"))!!.name)
        assertEquals(null, UpdateChecker.parse("""{"tag_name":"0.12"}""")!!.pickApk(listOf("arm64-v8a")))
    }

    @Test
    fun pickApk_legalEdition_picksOnlyLegalAssets_andTheFullEditionIgnoresThem() {
        val release = """{"tag_name":"0.23","assets":[
            {"name":"RadarWay-0.23-arm64-v8a.apk","browser_download_url":"https://e/f-arm64.apk"},
            {"name":"RadarWay-0.23-universal.apk","browser_download_url":"https://e/f-univ.apk"},
            {"name":"RadarWay-0.23-legal-arm64-v8a.apk","browser_download_url":"https://e/l-arm64.apk"},
            {"name":"RadarWay-0.23-legal-universal.apk","browser_download_url":"https://e/l-univ.apk"}
        ]}"""
        val info = UpdateChecker.parse(release)!!
        assertEquals("RadarWay-0.23-arm64-v8a.apk", info.pickApk(listOf("arm64-v8a"))!!.name)
        assertEquals("RadarWay-0.23-legal-arm64-v8a.apk", info.pickApk(listOf("arm64-v8a"), legal = true)!!.name)
        // Full edition never picks a legal asset, even as the universal/any fallback.
        assertEquals("RadarWay-0.23-universal.apk", info.pickApk(listOf("x86_64"))!!.name)
        // Legal edition falls back within legal assets only.
        assertEquals("RadarWay-0.23-legal-universal.apk", info.pickApk(listOf("x86_64"), legal = true)!!.name)

        // A release with no legal asset: the legal edition gets nothing (never the full APK).
        val fullOnly = """{"tag_name":"0.23","assets":[{"name":"RadarWay-0.23-arm64-v8a.apk","browser_download_url":"https://e/a.apk"}]}"""
        assertEquals(null, UpdateChecker.parse(fullOnly)!!.pickApk(listOf("arm64-v8a"), legal = true))
        // A release with only a legal asset: the full edition gets nothing either.
        val legalOnly = """{"tag_name":"0.23","assets":[{"name":"RadarWay-0.23-legal-arm64-v8a.apk","browser_download_url":"https://e/l.apk"}]}"""
        assertEquals(null, UpdateChecker.parse(legalOnly)!!.pickApk(listOf("arm64-v8a")))
    }

    @Test
    fun parse_customManifest_exposesItsSingleApkAsDownloadableAsset() {
        val info = UpdateChecker.parse(manifestJson)!!
        assertEquals(1, info.apkAssets.size)
        assertEquals("RadarWay-dev-0.10.apk", info.apkAssets[0].name)
        assertEquals(null, info.apkAssets[0].apiUrl)
        assertEquals("https://example.com/RadarWay-dev-0.10.apk", info.apkDownloadUrl(listOf("arm64-v8a")))
    }

    // --- GitHub releases list (the repo also publishes poi-fr-* data releases) -----------------

    private val releasesListJson = """
        [
          {
            "tag_name": "poi-fr-2027.01",
            "name": "POI index 2027.01",
            "body": "index data",
            "html_url": "https://github.com/example/radarway/releases/tag/poi-fr-2027.01",
            "draft": false,
            "prerelease": false,
            "assets": [
              {"name": "radarway-poi-fr.db.gz", "url": "https://api.github.com/example/assets/90", "size": 10}
            ]
          },
          {
            "tag_name": "v0.18",
            "name": "RadarWay 0.18",
            "body": "Newer app release.",
            "html_url": "https://github.com/example/radarway/releases/tag/v0.18",
            "draft": false,
            "prerelease": false,
            "assets": [
              {"name": "RadarWay-0.18-arm64-v8a.apk", "browser_download_url": "https://example.com/RadarWay-0.18-arm64-v8a.apk"},
              {"name": "RadarWay-0.18-universal.apk", "browser_download_url": "https://example.com/RadarWay-0.18-universal.apk"}
            ]
          },
          {
            "tag_name": "v0.17-hotfix-2",
            "name": "RadarWay 0.17-hotfix-2",
            "draft": false,
            "prerelease": false,
            "assets": [
              {"name": "RadarWay-0.17-hotfix-2-arm64-v8a.apk", "browser_download_url": "https://example.com/RadarWay-0.17-hotfix-2-arm64-v8a.apk"}
            ]
          }
        ]
    """.trimIndent()

    @Test
    fun parse_releaseList_picksTheNewestAppReleaseAndSkipsIndexReleases() {
        val info = UpdateChecker.parse(releasesListJson)!!

        assertEquals("0.18", info.version)
        assertEquals("RadarWay 0.18", info.name)
        assertEquals("Newer app release.", info.notes)
        assertEquals(2, info.apkAssets.size)
        assertEquals("RadarWay-0.18-arm64-v8a.apk", info.pickApk(listOf("arm64-v8a"))!!.name)
    }

    @Test
    fun parse_releaseList_ignoresDraftsPrereleasesAndTagsThatAreNotAppVersions() {
        val json = """
            [
              {"tag_name": "v0.19", "draft": true, "assets": []},
              {"tag_name": "v0.20", "prerelease": true, "assets": []},
              {"tag_name": "poi-fr-2027.01", "assets": []},
              {"tag_name": "framework-snapshot", "assets": []},
              {"tag_name": "v0.18", "assets": [{"name": "RadarWay-0.18-arm64-v8a.apk", "browser_download_url": "https://example.com/a.apk"}]}
            ]
        """.trimIndent()

        assertEquals("0.18", UpdateChecker.parse(json)!!.version)
    }

    @Test
    fun parse_releaseList_withOnlyDataReleasesOrGarbage_returnsNull() {
        val onlyData = """[{"tag_name":"poi-fr-2027.01","assets":[]}]"""
        assertNull(UpdateChecker.parse(onlyData))
        assertNull(UpdateChecker.parse("[not json"))
        assertNull(UpdateChecker.parse("[]"))
    }

    @Test
    fun check_withReleaseListUrl_findsNewerAppReleaseAndIgnoresNewerIndexRelease() {
        runBlocking {
            var requested: String? = null
            val checker = UpdateChecker(fetch = { url ->
                requested = url
                releasesListJson
            })
            val url = "https://api.github.com/repos/example/radarway/releases?per_page=30"

            val info = checker.check(url, "0.17-hotfix-2")

            assertEquals(url, requested)
            assertNotNull(info)
            assertEquals("0.18", info!!.version)
            // Current version already newest: no update shown even if the list has a newer index release.
            assertNull(checker.check(url, "0.18"))
        }
    }
}
