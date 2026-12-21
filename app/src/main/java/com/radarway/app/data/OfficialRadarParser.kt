package com.radarway.app.data

import com.radarway.app.core.AlertType
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarKind
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Simple WGS84 rectangle (degrees) used to restrict the official dataset to a region.
 *
 * @property minLat southern bound, inclusive.
 * @property maxLat northern bound, inclusive.
 * @property minLon western bound, inclusive.
 * @property maxLon eastern bound, inclusive.
 */
data class GeoBounds(
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double
) {
    fun contains(lat: Double, lon: Double): Boolean =
        lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon

    fun contains(point: LatLon): Boolean = contains(point.lat, point.lon)
}

/**
 * Result of parsing the official "Liste des radars fixes en France" CSV.
 *
 * Invariant: `parsed + skipped == totalRows`, where `totalRows` counts non-blank data rows
 * (header and blank lines excluded).
 *
 * @property radars successfully parsed rows, in file order.
 * @property totalRows number of non-blank data rows (header excluded).
 * @property skipped rows that could not be parsed (missing number, bad coordinates, too few columns...).
 * @property byKind row count per kind; always contains every [RadarKind] entry, zero when absent.
 */
data class RadarParseResult(
    val radars: List<Radar>,
    val totalRows: Int,
    val skipped: Int,
    val byKind: Map<RadarKind, Int>
)

/**
 * Pure-Kotlin parser for the official data.gouv.fr radar CSV.
 *
 * Expected header (separator `;`):
 * `Numéro de radar;Type de radar;Date de mise en service;VMA ;Latitude; Longitude`
 *
 * The parser tolerates: UTF-8 BOM, Latin-1 / mojibake accents in the header (`Numéro`, `Num\uFFFDro`,
 * `NumÃ©ro`), CRLF / LF / CR line endings, blank lines, trailing separators, `+` prefixed or comma
 * decimal coordinates, `NA` or empty VMA. Columns are matched positionally (0..5) unless the header
 * names them in another order, in which case the header names are used.
 *
 * No Android classes are referenced, so this object is unit-testable on a plain JVM.
 */
object OfficialRadarParser {

    /** Metropolitan France bounding box (lat 41.0..51.5, lon -5.5..10.0), bounds inclusive. */
    val METROPOLE_BOUNDS: GeoBounds = GeoBounds(minLat = 41.0, maxLat = 51.5, minLon = -5.5, maxLon = 10.0)

    /** Index of each field inside a `;`-separated row. */
    private data class ColumnMap(
        val number: Int,
        val kind: Int,
        val date: Int,
        val vma: Int,
        val lat: Int,
        val lon: Int
    ) {
        fun maxIndex(): Int = maxOf(number, kind, date, vma, lat, lon)
    }

    private val POSITIONAL = ColumnMap(number = 0, kind = 1, date = 2, vma = 3, lat = 4, lon = 5)

    // ---------------------------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------------------------

    /** Parse CSV [text] into radars, row counts and per-kind counts. */
    fun parse(text: String): RadarParseResult {
        val radars = ArrayList<Radar>(1024)
        var totalRows = 0
        var skipped = 0
        var columns: ColumnMap? = null
        var firstLineSeen = false

        for (rawLine in text.split('\n', '\r')) {
            val line = rawLine.removePrefix("\uFEFF").trim()
            if (line.isEmpty()) continue

            if (!firstLineSeen) {
                firstLineSeen = true
                if (looksLikeHeader(line)) {
                    columns = columnMapFromHeader(line)
                    continue
                }
            }

            totalRows++
            val map = columns ?: POSITIONAL
            val cells = line.split(';')
            if (cells.size <= map.maxIndex()) {
                skipped++
                continue
            }

            val number = cells[map.number].trim()
            if (number.isEmpty()) {
                skipped++
                continue
            }
            val lat = parseCoordinate(cells[map.lat])
            val lon = parseCoordinate(cells[map.lon])
            if (lat == null || lon == null || !isValidLat(lat) || !isValidLon(lon)) {
                skipped++
                continue
            }

            val rawKind = cells[map.kind].trim()
            radars += Radar(
                number = number,
                kind = radarKindFor(rawKind),
                rawKind = rawKind,
                commissionedRaw = cells[map.date].trim(),
                vmaKmh = parseVma(cells[map.vma]),
                lat = lat,
                lon = lon
            )
        }

        return RadarParseResult(
            radars = radars,
            totalRows = totalRows,
            skipped = skipped,
            byKind = countByKind(radars)
        )
    }

    /**
     * Parse CSV bytes from [input] using [charset].
     *
     * The bundled asset is ISO-8859-1 (`Numéro`), while a freshly downloaded file may be UTF-8;
     * [parseBytes] picks the right one automatically.
     */
    fun parseStream(input: InputStream, charset: Charset = Charsets.UTF_8): RadarParseResult =
        input.bufferedReader(charset).use { parse(it.readText()) }

    /**
     * Parse CSV bytes, detecting the encoding: UTF-8 when the payload is valid UTF-8 (with or without
     * BOM), ISO-8859-1 otherwise.
     */
    fun parseBytes(bytes: ByteArray): RadarParseResult = parse(decode(bytes))

    /** Decode raw CSV [bytes] as UTF-8 when possible, else as ISO-8859-1 (Latin-1). */
    fun decode(bytes: ByteArray): String {
        val hasUtf8Bom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        if (hasUtf8Bom) return String(bytes, Charsets.UTF_8)
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    /**
     * Kind for a raw `Type de radar` cell. Official `ET*` codes (case-insensitive) are matched
     * first; French labels an export may carry instead of codes are then recognised forgivingly
     * ("Radar de section", "Radar discriminant", "Radar fixe", "Radar tourelle", "Radar double
     * sens", "Radar feu rouge", "Radar passage à niveau", "Radar urbain"...). Unknown values
     * fall back to [RadarKind.OTHER].
     */
    fun radarKindFor(rawType: String?): RadarKind {
        val raw = rawType?.trim().orEmpty()
        if (raw.isEmpty()) return RadarKind.OTHER
        val byCode = RadarKind.fromCode(raw)
        if (byCode != RadarKind.OTHER) return byCode
        val key = normalise(raw)
        return when {
            key.contains("section") || key.contains("vitessemoyenne") -> RadarKind.ETVM
            key.contains("discriminant") || key.contains("poidslourd") -> RadarKind.ETD
            key.contains("feurouge") || key.contains("franchissement") -> RadarKind.ETFR
            key.contains("passageaniveau") -> RadarKind.ETPN
            key.contains("urbain") -> RadarKind.ETU
            key.contains("tourelle") || key.contains("doublesens") ||
                key.contains("nouvellegeneration") -> RadarKind.ETT
            key.contains("fixe") -> RadarKind.ETF
            else -> RadarKind.OTHER
        }
    }

    /**
     * SABRE [AlertType] for a raw `Type de radar` cell: average-speed section cameras become
     * [AlertType.SECTION_CONTROL], mobile cameras [AlertType.MOBILE_CAMERA], and every other
     * official fixed kind stays [AlertType.FIXED_CAMERA].
     */
    fun alertTypeFor(rawType: String?): AlertType {
        val raw = rawType?.trim().orEmpty()
        if (raw.isEmpty()) return AlertType.FIXED_CAMERA
        val key = normalise(raw)
        return when {
            key.contains("section") || key == "etvm" || key.contains("vitessemoyenne") ||
                key.contains("averagespeed") -> AlertType.SECTION_CONTROL
            key.contains("mobile") -> AlertType.MOBILE_CAMERA
            else -> AlertType.FIXED_CAMERA
        }
    }

    /** [alertTypeFor] applied to a parsed [Radar] (its raw type cell when present, else its code). */
    fun alertTypeFor(radar: Radar): AlertType =
        alertTypeFor(radar.rawKind.ifBlank { radar.kind.code })

    /** Keep only radars inside [METROPOLE_BOUNDS] (overseas departments are dropped). */
    fun filterMetropole(radars: List<Radar>): List<Radar> =
        radars.filter { METROPOLE_BOUNDS.contains(it.lat, it.lon) }

    /**
     * Normalise an attribution string for display: trims, collapses whitespace, replaces the
     * typographic apostrophe with `'` and falls back to [OFFICIAL_RADAR_ATTRIBUTION] when blank.
     */
    fun attribute(raw: String?): String {
        val cleaned = raw
            ?.replace('\u2019', '\'')
            ?.replace('\u2018', '\'')
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            .orEmpty()
        return if (cleaned.isEmpty()) OFFICIAL_RADAR_ATTRIBUTION else cleaned
    }

    // ---------------------------------------------------------------------------------------
    // Header handling
    // ---------------------------------------------------------------------------------------

    /** Lower-case, accent-fold and keep only `a-z0-9` so mojibake headers still compare equal. */
    private fun normalise(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.lowercase()) {
            val c = when (ch) {
                'à', 'á', 'â', 'ã', 'ä', 'å' -> 'a'
                'ç' -> 'c'
                'é', 'è', 'ê', 'ë' -> 'e'
                'ì', 'í', 'î', 'ï' -> 'i'
                'ñ' -> 'n'
                'ò', 'ó', 'ô', 'õ', 'ö' -> 'o'
                'ù', 'ú', 'û', 'ü' -> 'u'
                'ý', 'ÿ' -> 'y'
                'œ' -> 'o'
                else -> ch
            }
            if (c in 'a'..'z' || c in '0'..'9') sb.append(c)
        }
        return sb.toString()
    }

    /**
     * A first line counts as a header when at least two of its cells look like known column
     * names. Checking every cell (not just the first) keeps the parser working when a future
     * export reorders the columns. Data rows never match: their cells are numbers, kind codes
     * and dates, none of which hit a column-name prefix.
     */
    private fun looksLikeHeader(line: String): Boolean {
        val cells = line.split(';')
        if (cells.size < 2) return false
        var hits = 0
        for (raw in cells) {
            val name = normalise(raw)
            if (name.isEmpty()) continue
            val isColumnName = name.startsWith("num") || name == "n" || name == "no" ||
                name.startsWith("type") || name.contains("date") || name == "vma" ||
                name.startsWith("lat") || name.startsWith("lon")
            if (isColumnName) hits++
        }
        return hits >= 2
    }

    private fun columnMapFromHeader(line: String): ColumnMap {
        val cells = line.split(';')
        var number = -1
        var kind = -1
        var date = -1
        var vma = -1
        var lat = -1
        var lon = -1
        for ((index, raw) in cells.withIndex()) {
            val name = normalise(raw)
            if (name.isEmpty()) continue
            when {
                number < 0 && (name.startsWith("num") || name == "n" || name == "no") -> number = index
                kind < 0 && name.contains("type") -> kind = index
                date < 0 && name.contains("date") -> date = index
                vma < 0 && name == "vma" -> vma = index
                lat < 0 && name.contains("lat") -> lat = index
                lon < 0 && name.contains("lon") -> lon = index
            }
        }
        val map = ColumnMap(number, kind, date, vma, lat, lon)
        val indices = listOf(number, kind, date, vma, lat, lon)
        return if (indices.all { it >= 0 } && indices.distinct().size == 6) map else POSITIONAL
    }

    // ---------------------------------------------------------------------------------------
    // Cell parsing
    // ---------------------------------------------------------------------------------------

    /** `+45.361`, `-1.2345`, `45,361` or ` 2.5 ` → Double; blank or garbage → null. */
    private fun parseCoordinate(raw: String): Double? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("+")) s = s.substring(1).trim()
        if (s.contains(',')) {
            s = if (s.contains('.')) s.replace(",", "") else s.replace(',', '.')
        }
        val value = s.toDoubleOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return value
    }

    /** `70` → 70; `NA`, `N/A`, `-` or blank → null; `70 km/h` or `70.0` → 70. */
    private fun parseVma(raw: String): Int? {
        var s = raw.trim()
        if (s.endsWith("km/h", ignoreCase = true)) s = s.dropLast(4).trim()
        if (s.isEmpty()) return null
        if (s.equals("NA", ignoreCase = true) || s.equals("N/A", ignoreCase = true) || s == "-") return null
        s.toIntOrNull()?.let { return it }
        s.replace(',', '.').toDoubleOrNull()?.let { return it.toInt() }
        return null
    }

    private fun isValidLat(lat: Double): Boolean = lat >= -90.0 && lat <= 90.0
    private fun isValidLon(lon: Double): Boolean = lon >= -180.0 && lon <= 180.0

    private fun countByKind(radars: List<Radar>): Map<RadarKind, Int> {
        val counts = LinkedHashMap<RadarKind, Int>(RadarKind.entries.size)
        for (kind in RadarKind.entries) counts[kind] = 0
        for (radar in radars) counts[radar.kind] = (counts[radar.kind] ?: 0) + 1
        return counts
    }
}
