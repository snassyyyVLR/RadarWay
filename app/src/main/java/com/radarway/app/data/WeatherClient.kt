package com.radarway.app.data

import com.radarway.app.nav.Http
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Coarse weather category derived from the WMO weather code (Open-Meteo `weather_code`). */
enum class WeatherKind { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, RAIN, SNOW, STORM, UNKNOWN }

/** Current conditions snapshot used to tint the UI. [code] is the raw WMO code (-1 = unknown). */
data class WeatherSnapshot(
    val kind: WeatherKind,
    val code: Int = -1,
    val temperatureC: Double? = null
)

/** WMO weather-code → [WeatherKind] mapping (Open-Meteo documentation). */
object WeatherCodes {
    /**
     * 0–1 clear, 2 partly cloudy, 3 cloudy, 45/48 fog; 51–67 and 80–82 rain (66/67 freezing rain);
     * 71–77 and 85–86 snow; 95–99 thunderstorm; anything else unknown.
     */
    fun kind(code: Int): WeatherKind = when (code) {
        0, 1 -> WeatherKind.CLEAR
        2 -> WeatherKind.PARTLY_CLOUDY
        3 -> WeatherKind.CLOUDY
        45, 48 -> WeatherKind.FOG
        in 51..67, in 80..82 -> WeatherKind.RAIN
        in 71..77, in 85..86 -> WeatherKind.SNOW
        in 95..99 -> WeatherKind.STORM
        else -> WeatherKind.UNKNOWN
    }
}

/**
 * Open-Meteo current-conditions client (keyless, no API token).
 *
 * [fetch] is injectable so unit tests never touch the network; parsing is pure ([parse]).
 */
class WeatherClient(
    private val fetch: suspend (url: String) -> String = { url ->
        withContext(Dispatchers.IO) {
            Http.get(url, mapOf("User-Agent" to "RadarWay/0.11 (Android)"))
        }
    }
) {

    /** Current weather at ([lat], [lon]); null on any failure, never throws except cancellation. */
    suspend fun current(lat: Double, lon: Double): WeatherSnapshot? {
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val body = try {
            fetch(buildUrl(lat, lon))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        return parse(body)
    }

    /** Open-Meteo forecast URL for the current conditions at ([lat], [lon]). */
    internal fun buildUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=" + String.format(Locale.ROOT, "%.4f", lat) +
            "&longitude=" + String.format(Locale.ROOT, "%.4f", lon) +
            "&current=weather_code,temperature_2m,is_day&timezone=auto"

    /**
     * Parses an Open-Meteo response: `current.weather_code`, `current.temperature_2m` (optional)
     * and `current.is_day`. Returns null on malformed JSON or a missing/negative weather code.
     */
    internal fun parse(json: String): WeatherSnapshot? {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        val current = root.optJSONObject("current") ?: return null
        if (!current.has("weather_code") || current.isNull("weather_code")) return null
        val code = current.optInt("weather_code", -1)
        if (code < 0) return null
        val temp = if (current.has("temperature_2m") && !current.isNull("temperature_2m")) {
            current.optDouble("temperature_2m", Double.NaN).let { if (it.isFinite()) it else null }
        } else {
            null
        }
        return WeatherSnapshot(kind = WeatherCodes.kind(code), code = code, temperatureC = temp)
    }
}
