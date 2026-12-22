package com.radarway.app.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PoiIndexManagerTest {

    private val releasesJson = """
        [
          {"tag_name": "v0.17", "assets": [{"name": "RadarWay-0.17-universal.apk", "url": "https://api.github.com/apk"}]},
          {"tag_name": "poi-fr-2026.12", "assets": [
            {"name": "radarway-poi-fr.db.gz", "url": "https://api.github.com/db", "size": 84065320},
            {"name": "radarway-poi-fr.db.gz.sha256", "url": "https://api.github.com/sha", "size": 95}
          ]}
        ]
    """.trimIndent()

    private fun manager(
        getJson: suspend (String, String?) -> String,
        getAssetText: suspend (String, String?) -> String = { _, _ -> "" }
    ): PoiIndexManager {
        val base = File(System.getProperty("java.io.tmpdir") ?: ".", "rw-poi-manager-test-${System.nanoTime()}")
        return PoiIndexManager(
            filesDir = File(base, "files"),
            cacheDir = File(base, "cache"),
            getJson = getJson,
            getAssetText = getAssetText
        )
    }

    @Test
    fun latestRelease_readsTheReleasesEndpointAndPicksTheNewestIndexRelease() = runBlocking {
        var urlCalled: String? = null
        val m = manager(getJson = { url, token ->
            urlCalled = url
            assertEquals("tok", token)
            releasesJson
        })

        val release = m.latestRelease("tok")

        assertNotNull(release)
        assertEquals(PoiIndexReleases.DEFAULT_RELEASES_URL, urlCalled)
        assertEquals("poi-fr-2026.12", release?.tag)
        assertEquals("https://api.github.com/db", release?.url)
        assertEquals("https://api.github.com/sha", release?.sha256Url)
    }

    @Test
    fun latestRelease_returnsNullWhenTheEndpointFails() = runBlocking {
        val m = manager(getJson = { _, _ -> throw java.io.IOException("HTTP 500") })

        assertNull(m.latestRelease(null))
    }

    @Test
    fun refreshStatus_withoutADatabaseReportsUnavailable() {
        val m = manager(getJson = { _, _ -> releasesJson })

        m.refreshStatus()

        assertEquals(false, m.status.value.available)
        assertEquals(true, m.download.value is PoiIndexDownloadState.Idle)
    }

    @Test
    fun markFailed_publishesAFailedState() {
        val m = manager(getJson = { _, _ -> releasesJson })

        m.markFailed("no index release found")

        val state = m.download.value as? PoiIndexDownloadState.Failed
        assertEquals("no index release found", state?.message)
    }
}
