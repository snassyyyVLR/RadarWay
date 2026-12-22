package com.radarway.app.data

import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.coroutines.cancellation.CancellationException as KtCancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WMO code mapping, JSON parsing and injected-fetch behaviour of [WeatherClient]. */
class WeatherClientTest {

    private val client = WeatherClient(fetch = { error("network must not be used in parse tests") })

    @Test
    fun wmoCodesMapToWeatherKinds() {
        assertEquals(WeatherKind.CLEAR, WeatherCodes.kind(0))
        assertEquals(WeatherKind.CLEAR, WeatherCodes.kind(1))
        assertEquals(WeatherKind.PARTLY_CLOUDY, WeatherCodes.kind(2))
        assertEquals(WeatherKind.CLOUDY, WeatherCodes.kind(3))
        assertEquals(WeatherKind.FOG, WeatherCodes.kind(45))
        assertEquals(WeatherKind.FOG, WeatherCodes.kind(48))
        for (code in listOf(51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82)) {
            assertEquals("WMO $code should be RAIN", WeatherKind.RAIN, WeatherCodes.kind(code))
        }
        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            assertEquals("WMO $code should be SNOW", WeatherKind.SNOW, WeatherCodes.kind(code))
        }
        for (code in listOf(95, 96, 99)) {
            assertEquals("WMO $code should be STORM", WeatherKind.STORM, WeatherCodes.kind(code))
        }
        for (code in listOf(-1, 4, 20, 50, 68, 70, 78, 79, 83, 84, 87, 90, 94, 100)) {
            assertEquals("WMO $code should be UNKNOWN", WeatherKind.UNKNOWN, WeatherCodes.kind(code))
        }
    }

    @Test
    fun parsesValidOpenMeteoResponse() {
        val json = """
            {"latitude":48.85,"longitude":2.35,"timezone":"Europe/Paris",
             "current":{"time":"2026-06-21T12:00","interval":900,
                        "weather_code":2,"temperature_2m":14.5,"is_day":1}}
        """.trimIndent()
        val snapshot = client.parse(json)
        assertNotNull(snapshot)
        assertEquals(WeatherKind.PARTLY_CLOUDY, snapshot!!.kind)
        assertEquals(2, snapshot.code)
        assertEquals(14.5, snapshot.temperatureC!!, 1e-9)
    }

    @Test
    fun parsesRainAndMissingTemperature() {
        val rain = client.parse("""{"current":{"weather_code":63,"temperature_2m":9.25,"is_day":0}}""")
        assertEquals(WeatherSnapshot(WeatherKind.RAIN, 63, 9.25), rain)

        val noTemp = client.parse("""{"current":{"weather_code":0,"is_day":1}}""")
        assertEquals(WeatherSnapshot(WeatherKind.CLEAR, 0, null), noTemp)

        val nullTemp = client.parse("""{"current":{"weather_code":95,"temperature_2m":null}}""")
        assertEquals(WeatherSnapshot(WeatherKind.STORM, 95, null), nullTemp)
    }

    @Test
    fun malformedResponsesReturnNull() {
        assertNull(client.parse("not json"))
        assertNull(client.parse(""))
        assertNull(client.parse("{}"))
        assertNull(client.parse("""{"current":null}"""))
        assertNull(client.parse("""{"current":{}}"""))
        assertNull(client.parse("""{"current":{"temperature_2m":12.0}}"""))
        assertNull(client.parse("""{"current":{"weather_code":null}}"""))
        assertNull(client.parse("""{"current":{"weather_code":"oops"}}"""))
    }

    @Test
    fun currentBuildsOpenMeteoUrlAndParsesResponse() = runBlocking {
        var requested = ""
        val stub = WeatherClient { url ->
            requested = url
            """{"current":{"weather_code":61,"temperature_2m":12.5,"is_day":0}}"""
        }
        val snapshot = stub.current(48.8566, 2.3522)
        assertEquals(WeatherSnapshot(WeatherKind.RAIN, 61, 12.5), snapshot)
        assertTrue(requested.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(requested.contains("latitude=48.8566"))
        assertTrue(requested.contains("longitude=2.3522"))
        assertTrue(requested.contains("current=weather_code,temperature_2m,is_day"))
        assertTrue(requested.contains("timezone=auto"))
    }

    @Test
    fun currentReturnsNullOnFetchFailure() = runBlocking {
        val failing = WeatherClient { throw IOException("offline") }
        assertNull(failing.current(48.8566, 2.3522))

        val garbage = WeatherClient { "<html>error</html>" }
        assertNull(garbage.current(48.8566, 2.3522))
    }

    @Test
    fun currentRejectsInvalidCoordinatesWithoutFetching() = runBlocking {
        var called = false
        val stub = WeatherClient { called = true; "{}" }
        assertNull(stub.current(Double.NaN, 2.0))
        assertNull(stub.current(95.0, 2.0))
        assertNull(stub.current(48.0, 200.0))
        assertFalse("fetch must not run for invalid coordinates", called)
    }

    @Test
    fun currentRethrowsCancellation() {
        var cancelled = false
        try {
            runBlocking {
                val stub = WeatherClient { throw KtCancellationException("cancelled") }
                stub.current(48.8566, 2.3522)
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue("CancellationException must propagate", cancelled)
    }
}
