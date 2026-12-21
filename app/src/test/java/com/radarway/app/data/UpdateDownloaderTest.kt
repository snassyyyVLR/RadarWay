package com.radarway.app.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the in-app APK downloader helpers (no network, no Android). */
class UpdateDownloaderTest {

    @Test
    fun apkFileName_keepsVersionCleanAndSafe() {
        assertEquals("RadarWay-0.12.apk", UpdateDownloader.apkFileName("0.12"))
        assertEquals("RadarWay-0.12-hotfix-1.apk", UpdateDownloader.apkFileName(" 0.12-hotfix-1 "))
        assertEquals("RadarWay-update.apk", UpdateDownloader.apkFileName("   "))
        // Path/cross-platform separators and spaces are neutralised.
        val sanitized = UpdateDownloader.apkFileName("../0.12 beta")
        assertFalse(sanitized.contains("/"))
        assertFalse(sanitized.contains(" "))
        assertTrue(sanitized.startsWith("RadarWay-"))
        assertTrue(sanitized.endsWith(".apk"))
    }

    @Test
    fun apkDir_isUnderTheCacheDir() {
        val cache = File("/tmp/cache")
        assertEquals(File(cache, "updates"), UpdateDownloader.apkDir(cache))
    }

    @Test
    fun hostOf_parsesHosts() {
        assertEquals("api.github.com", UpdateDownloader.hostOf("https://api.github.com/repos/a/b/releases/assets/1"))
        assertEquals("objects.githubusercontent.com",
            UpdateDownloader.hostOf("https://objects.githubusercontent.com/x?y=1"))
        assertEquals(null, UpdateDownloader.hostOf("not a url"))
    }

    @Test
    fun keepAuthAcrossRedirect_onlyForSameHost() {
        assertTrue(
            UpdateDownloader.keepAuthAcrossRedirect(
                "https://api.github.com/repos/a/b/releases/assets/1",
                "https://api.github.com/other"
            )
        )
        // GitHub redirects asset downloads to a signed storage URL on another host: the
        // Authorization header must NOT be forwarded there.
        assertFalse(
            UpdateDownloader.keepAuthAcrossRedirect(
                "https://api.github.com/repos/a/b/releases/assets/1",
                "https://objects.githubusercontent.com/abc?sig=xyz"
            )
        )
        // http -> https on the same host still counts as the same host.
        assertTrue(
            UpdateDownloader.keepAuthAcrossRedirect(
                "http://api.github.com/x",
                "https://api.github.com/y"
            )
        )
        assertFalse(UpdateDownloader.keepAuthAcrossRedirect("not a url", "https://api.github.com/x"))
        assertFalse(UpdateDownloader.keepAuthAcrossRedirect("https://api.github.com/x", "/relative"))
    }

    @Test
    fun downloadingState_reportsFractionOrUnknown() {
        assertEquals(0.5f, (UpdateDownloadState.Downloading(50, 100) as UpdateDownloadState.Downloading).fraction, 0.0001f)
        assertEquals(1f, UpdateDownloadState.Downloading(120, 100).fraction, 0.0001f)
        assertEquals(-1f, UpdateDownloadState.Downloading(10, -1).fraction, 0.0001f)
        assertEquals(-1f, UpdateDownloadState.Downloading(10, 0).fraction, 0.0001f)
    }

    @Test
    fun downloadTo_missingServer_throwsAndLeavesNoPartialFile() {
        // An unreachable local port fails fast (connection refused); the downloader must clean up
        // the .part temp file and report an IOException instead of crashing.
        runBlocking {
            val dir = File(System.getProperty("java.io.tmpdir"), "rw-dl-test-" + System.nanoTime())
            dir.mkdirs()
            val target = File(dir, "RadarWay-0.12.apk")
            var failed = false
            try {
                UpdateDownloader().downloadTo(
                    file = target,
                    url = "http://127.0.0.1:9/RadarWay.apk",
                    token = "t",
                    expectedSizeBytes = 100
                )
            } catch (e: java.io.IOException) {
                failed = true
            }
            assertTrue("expected an IOException", failed)
            assertFalse(target.exists())
            assertFalse(File(dir, "RadarWay-0.12.apk.part").exists())
            dir.deleteRecursively()
        }
    }
}
