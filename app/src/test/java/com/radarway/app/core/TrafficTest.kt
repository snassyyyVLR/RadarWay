package com.radarway.app.core

import com.radarway.app.data.TrafficClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the shared TomTom flow sheet parsing / bucketing / nearby filtering. */
class TrafficTest {

    @Test
    fun levelFor_bucketsByRelativeSpeedAndClosures() {
        assertEquals(TrafficLevel.FREE, TrafficSheet.levelFor(1.0, closed = false))
        assertEquals(TrafficLevel.FREE, TrafficSheet.levelFor(0.7, closed = false))
        assertEquals(TrafficLevel.SLOW, TrafficSheet.levelFor(0.69, closed = false))
        assertEquals(TrafficLevel.SLOW, TrafficSheet.levelFor(0.4, closed = false))
        assertEquals(TrafficLevel.JAM, TrafficSheet.levelFor(0.39, closed = false))
        assertEquals(TrafficLevel.JAM, TrafficSheet.levelFor(0.0, closed = false))
        assertEquals(TrafficLevel.CLOSED, TrafficSheet.levelFor(0.9, closed = true))
        // Unknown relative speed: treated as free-flowing (never red without data).
        assertEquals(TrafficLevel.FREE, TrafficSheet.levelFor(null, closed = false))
        assertEquals(TrafficLevel.FREE, TrafficSheet.levelFor(Double.NaN, closed = false))
    }

    @Test
    fun levelCode_isLowercaseWireName() {
        assertEquals("free", TrafficSheet.levelCode(TrafficLevel.FREE))
        assertEquals("slow", TrafficSheet.levelCode(TrafficLevel.SLOW))
        assertEquals("jam", TrafficSheet.levelCode(TrafficLevel.JAM))
        assertEquals("closed", TrafficSheet.levelCode(TrafficLevel.CLOSED))
    }

    @Test
    fun parseSheet_readsSegmentsWithLevels() {
        val json = """{"generated_at":1700000000,"segments":[
            {"c":"motorway","r":0.85,"v":"full","x":0,"p":[[48.85,2.35],[48.86,2.36]]},
            {"c":"primary","r":0.55,"v":"full","x":0,"p":[[48.80,2.30],[48.81,2.31],[48.82,2.32]]},
            {"c":"primary","r":0.20,"v":"full","x":0,"p":[[48.70,2.20],[48.71,2.21]]},
            {"c":"secondary","r":0.90,"v":"full","x":1,"p":[[48.60,2.10],[48.61,2.11]]},
            {"c":"broken","r":0.5,"p":[[48.60,2.10]]},
            {"c":"broken2","p":"nope"},
            {"p":[[48.60,2.10],[48.61,2.11]]}
        ]}"""
        val segments = TrafficSheet.parseSheet(json)
        assertEquals(5, segments.size)
        assertEquals(TrafficLevel.FREE, segments[0].level)
        assertEquals(0.85, segments[0].relative!!, 1e-9)
        assertEquals(2, segments[0].points.size)
        assertEquals(TrafficLevel.SLOW, segments[1].level)
        assertEquals(3, segments[1].points.size)
        assertEquals(TrafficLevel.JAM, segments[2].level)
        assertEquals(TrafficLevel.CLOSED, segments[3].level)
        // A segment without "r": relative null → free.
        assertNull(segments[4].relative)
        assertEquals(TrafficLevel.FREE, segments[4].level)
    }

    @Test
    fun parseSheet_isForgiving() {
        assertTrue(TrafficSheet.parseSheet("").isEmpty())
        assertTrue(TrafficSheet.parseSheet("garbage").isEmpty())
        assertTrue(TrafficSheet.parseSheet("{}").isEmpty())
        assertTrue(TrafficSheet.parseSheet("""{"segments":[]}""").isEmpty())
    }

    @Test
    fun near_keepsSegmentsAroundTheCentreNearestFirstWithALimit() {
        val center = LatLon(48.85, 2.35)
        fun seg(lat: Double): TrafficSegment = TrafficSegment(
            points = listOf(LatLon(lat, 2.35), LatLon(lat + 0.001, 2.35)),
            level = TrafficLevel.FREE,
            relative = 0.9
        )
        // Midpoints at lat + 0.0005: distances 0 m, ~556 m, ~1 112 m, and one 33 km away.
        val segments = listOf(seg(48.80), seg(48.851), seg(48.85), seg(48.8495))
        val near = TrafficSheet.near(segments, center, radiusMeters = 5_000.0, limit = 2)
        assertEquals(2, near.size)
        // Midpoints: seg(48.8495) → 48.8505 (≈55 m), seg(48.85) → 48.851 (≈111 m).
        assertEquals(48.8495, near[0].points[0].lat, 1e-9)
        assertEquals(48.85, near[1].points[0].lat, 1e-9)
        // Radius excludes the far segment, limit <= 0 yields nothing.
        assertEquals(3, TrafficSheet.near(segments, center, radiusMeters = 5_000.0, limit = 10).size)
        assertTrue(TrafficSheet.near(segments, center, radiusMeters = 5_000.0, limit = 0).isEmpty())
        assertTrue(TrafficSheet.near(segments, LatLon(Double.NaN, 2.35), 5_000.0, 10).isEmpty())
    }

    @Test
    fun manifestGeneratedAt_parsesOrNulls() {
        assertEquals(1700000000L, TrafficClient.parseManifestGeneratedAt("""{"generated_at":1700000000}"""))
        assertNull(TrafficClient.parseManifestGeneratedAt("""{"generated_at":0}"""))
        assertNull(TrafficClient.parseManifestGeneratedAt("garbage"))
        assertNull(TrafficClient.parseManifestGeneratedAt(null))
    }

    @Test
    fun parseSheetData_scansIntoCompactSegmentsWithAnyKeyOrder() {
        val json = """{"generated_at":1700000000,"segments":[
            {"c":"motorway","r":0.85,"v":"full","x":0,"p":[[48.85,2.35],[48.86,2.36]]},
            {"p":[[48.80,2.30],[48.81,2.31],[48.82,2.32]],"x":1,"r":0.2},
            {"c":"broken","r":0.5,"p":[[48.60,2.10]]},
            {"p":[[48.60,2.10],[48.61,2.11]]},
            {"p":"nope","r":0.5}
        ]}"""
        val data = TrafficSheet.parseSheetData(json)
        assertEquals(1700000000L, data.generatedAt)
        assertEquals(3, data.segmentCount)
        assertEquals(7, data.pointCount)
        val first = data.segment(0)
        assertEquals(TrafficLevel.FREE, first.level)
        assertEquals(0.85, first.relative!!, 1e-9)
        assertEquals(2, first.points.size)
        assertEquals(48.85, first.points[0].lat, 1e-9)
        // Keys after "p", closed flag (x=1) wins over the relative speed.
        val second = data.segment(1)
        assertEquals(TrafficLevel.CLOSED, second.level)
        assertEquals(0.2, second.relative!!, 1e-9)
        assertEquals(3, second.points.size)
        // No "r": relative null → free.
        val third = data.segment(2)
        assertNull(third.relative)
        assertEquals(TrafficLevel.FREE, third.level)
        // The legacy list parse returns the same segments.
        assertEquals(3, TrafficSheet.parseSheet(json).size)
        // The streaming reader path yields the same compact data.
        val viaReader = TrafficSheet.parseSheetData(java.io.StringReader(json))
        assertEquals(data.segmentCount, viaReader.segmentCount)
        assertEquals(data.pointCount, viaReader.pointCount)
        assertEquals(data.generatedAt, viaReader.generatedAt)
    }

    @Test
    fun parseSheetData_skipsUnknownNestedValuesAndEscapes() {
        val json = """{"meta":{"a":"x\"y","b":[1,2,{"c":3}]},"generated_at":42,"segments":[
            {"c":"primary","note":"braces } ] \" quote","p":[[48.0,2.0],[48.1,2.1]]}
        ]}"""
        val data = TrafficSheet.parseSheetData(json)
        assertEquals(42L, data.generatedAt)
        assertEquals(1, data.segmentCount)
        assertEquals(48.1, data.segment(0).points[1].lat, 1e-9)
    }

    @Test
    fun trafficData_near_selectsNearestSegmentsAroundTheCentre() {
        val json = """{"segments":[
            {"r":0.9,"p":[[48.85,2.35],[48.86,2.36]]},
            {"r":0.5,"p":[[48.80,2.30],[48.81,2.31]]},
            {"r":0.2,"p":[[48.84,2.35],[48.85,2.35]]}
        ]}"""
        val data = TrafficSheet.parseSheetData(json)
        // Midpoints (points[size / 2]): (48.86,2.36), (48.81,2.31), (48.85,2.35).
        val near = data.near(LatLon(48.86, 2.36), 5_000.0, 10)
        assertEquals(2, near.size)
        assertEquals(48.85, near[0].points[0].lat, 1e-9)
        // The third segment (midpoint 48.85,2.35) is next; the 48.81 midpoint is > 5 km away.
        assertTrue(data.near(LatLon(48.86, 2.36), 5_000.0, 1).size == 1)
        assertTrue(data.near(LatLon(48.86, 2.36), 5_000.0, 0).isEmpty())
        assertTrue(data.near(LatLon(Double.NaN, 2.35), 5_000.0, 10).isEmpty())
        assertTrue(TrafficData.EMPTY.near(LatLon(48.86, 2.36), 5_000.0, 10).isEmpty())
    }

    @Test
    fun parseSheetData_growsPastTheInitialSegmentCapacity() {
        // More segments and points than the scanner's initial arrays hold (512 / 4096).
        val sb = StringBuilder("""{"generated_at":1,"segments":[""")
        val n = 700
        for (i in 0 until n) {
            if (i > 0) sb.append(',')
            val lat = 48.0 + i * 0.001
            sb.append("""{"r":0.9,"p":[[$lat,2.0],[$lat,2.01],[$lat,2.02]]}""")
        }
        sb.append("]}")
        val data = TrafficSheet.parseSheetData(sb.toString())
        assertEquals(n, data.segmentCount)
        assertEquals(n * 3, data.pointCount)
        assertEquals(48.0, data.segment(0).points[0].lat, 1e-9)
        assertEquals(48.699, data.segment(n - 1).points[0].lat, 1e-9)
        assertEquals(3, data.segment(n - 1).points.size)
    }

    @Test
    fun trafficClient_cachesTheGzipSheetAndReadsItBackOffline() {
        val json = """{"generated_at":1700000000,"segments":[
            {"r":0.9,"p":[[48.85,2.35],[48.86,2.36]]},
            {"r":0.2,"p":[[48.80,2.30],[48.81,2.31]]}
        ]}"""
        val gz = java.io.ByteArrayOutputStream().also { bos ->
            java.util.zip.GZIPOutputStream(bos).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        val dir = java.nio.file.Files.createTempDirectory("rw-traffic-cache").toFile()
        try {
            val cache = java.io.File(dir, "traffic-sheet.json.gz")
            kotlinx.coroutines.runBlocking {
                val client = TrafficClient(
                    openSheetStream = { java.io.ByteArrayInputStream(gz) },
                    cacheFile = cache
                )
                val data = client.sheet()!!
                assertEquals(2, data.segmentCount)
                assertTrue(cache.isFile)

                // Next run offline: the cached gz is parsed without any network call.
                val offline = TrafficClient(
                    openSheetStream = { throw java.io.IOException("offline") },
                    cacheFile = cache
                )
                val cached = offline.cachedSheet()!!
                assertEquals(2, cached.segmentCount)
                assertEquals(1700000000L, cached.generatedAt)
                assertNull(offline.sheet())
                // A corrupt cache is dropped, never crashes.
                cache.writeText("not gzip")
                assertNull(offline.cachedSheet())
                assertTrue(!cache.exists())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
