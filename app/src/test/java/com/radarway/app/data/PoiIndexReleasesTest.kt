package com.radarway.app.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoiIndexReleasesTest {

    private val releases = """
        [
          {"tag_name": "v0.16", "assets": [
            {"name": "RadarWay-0.16-universal.apk", "url": "https://api.github.com/x", "size": 10}
          ]},
          {"tag_name": "poi-fr-2026.11", "assets": [
            {"name": "radarway-poi-fr.db.gz", "url": "https://api.github.com/a11", "size": 100},
            {"name": "radarway-poi-fr.db.gz.sha256", "url": "https://api.github.com/s11", "size": 80}
          ]},
          {"tag_name": "poi-fr-2026.12", "assets": [
            {"name": "radarway-poi-fr.db.gz", "url": "https://api.github.com/a12",
             "browser_download_url": "https://github.com/x/a12", "size": 200},
            {"name": "radarway-poi-fr.db.gz.sha256", "url": "https://api.github.com/s12", "size": 80}
          ]}
        ]
    """.trimIndent()

    @Test
    fun pick_choosesNewestPrefixedReleaseAndItsArchive() {
        val release = PoiIndexReleases.pick(releases)

        assertNotNull(release)
        assertEquals("poi-fr-2026.12", release!!.tag)
        assertEquals("2026.12", release.version)
        assertEquals("radarway-poi-fr.db.gz", release.assetName)
        assertEquals("https://api.github.com/a12", release.assetUrl)
        assertEquals("https://github.com/x/a12", release.downloadUrl)
        assertEquals(200L, release.sizeBytes)
        assertEquals("https://api.github.com/s12", release.sha256Url)
        assertEquals("https://api.github.com/a12", release.url)
    }

    @Test
    fun pick_ignoresReleasesWithoutThePrefixOrWithoutAnArchive() {
        val json = """
            [
              {"tag_name": "v0.16", "assets": [{"name": "RadarWay-0.16.apk", "url": "u"}]},
              {"tag_name": "poi-fr-2026.12", "assets": [{"name": "notes.txt", "url": "u"}]}
            ]
        """.trimIndent()

        assertNull(PoiIndexReleases.pick(json))
    }

    @Test
    fun pick_returnsNullOnBrokenJson() {
        assertNull(PoiIndexReleases.pick("not json"))
        assertNull(PoiIndexReleases.pick("{}"))
    }

    @Test
    fun pick_prefersTheCanonicalArchiveNameWhenSeveralArchivesExist() {
        val json = """
            [{"tag_name": "poi-fr-2026.12", "assets": [
              {"name": "other.db.gz", "url": "https://api.github.com/other"},
              {"name": "radarway-poi-fr.db.gz", "url": "https://api.github.com/canonical"}
            ]}]
        """.trimIndent()

        val release = PoiIndexReleases.pick(json)
        assertEquals("radarway-poi-fr.db.gz", release?.assetName)
        assertEquals("https://api.github.com/canonical", release?.assetUrl)
    }

    @Test
    fun versionNewer_comparesNumerically() {
        assertTrue(PoiIndexReleases.versionNewer("2026.12", "2026.11"))
        assertTrue(PoiIndexReleases.versionNewer("2027.01", "2026.12"))
        assertTrue(PoiIndexReleases.versionNewer("2026.12", "2026.9"))
        assertFalse(PoiIndexReleases.versionNewer("2026.12", "2026.12"))
        assertFalse(PoiIndexReleases.versionNewer("2026.11", "2026.12"))
    }

    @Test
    fun parseSha256_readsTheHexDigestOfASha256sumFile() {
        val text = "b1946ac92492d2347c6235b4d2611184b1946ac92492d2347c6235b4d2611184  radarway-poi-fr.db.gz\n"
        assertEquals(
            "b1946ac92492d2347c6235b4d2611184b1946ac92492d2347c6235b4d2611184",
            PoiIndexReleases.parseSha256(text)
        )
        assertNull(PoiIndexReleases.parseSha256("no digest here"))
    }

    @Test
    fun sha256Hex_matchesTheKnownDigestOfAbc() {
        val file = File.createTempFile("poi-sha", ".bin")
        try {
            file.writeText("abc")
            val hex = PoiIndexReleases.sha256Hex(file)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hex)
            assertTrue(PoiIndexReleases.matches("BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD", hex))
            assertFalse(PoiIndexReleases.matches("deadbeef", hex))
        } finally {
            file.delete()
        }
    }
}
