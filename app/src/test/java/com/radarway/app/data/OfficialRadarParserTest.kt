package com.radarway.app.data

import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarDatasetMeta
import com.radarway.app.core.RadarKind
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [OfficialRadarParser]: synthetic CSVs covering every tolerated quirk, plus a
 * test against the real bundled asset (unit tests run with the module directory as working dir).
 */
class OfficialRadarParserTest {

    private val header = "Numéro de radar;Type de radar;Date de mise en service;VMA ;Latitude; Longitude"

    private fun radar(
        number: String,
        kind: RadarKind = RadarKind.ETT,
        lat: Double = 48.0,
        lon: Double = 2.0
    ): Radar = Radar(
        number = number,
        kind = kind,
        rawKind = kind.code,
        commissionedRaw = "01/01/2020 00:00",
        vmaKmh = 80,
        lat = lat,
        lon = lon
    )

    // ---------------------------------------------------------------------------------------
    // Synthetic CSV: mojibake/BOM header, + coordinates, NA VMA, blank lines, malformed rows
    // ---------------------------------------------------------------------------------------

    @Test
    fun parse_syntheticCsv_withBomMojibakeAndDirtyRows() {
        val csv = buildString {
            append('\uFEFF')
            append("Num\uFFFDro de radar;Type de radar;Date de mise en service;VMA ;Latitude; Longitude")
            append("\r\n")
            append("\r\n")
            append("12001;ETD;31/10/2011 00:00;70;+45.361;+4.2526") // 1: ETD, vma 70
            append("\r\n")
            append("12002;ETF;01/01/2015 00:00;NA;+48.0;+2.0") // 2: VMA NA -> null
            append("\r\n")
            append("12003;ETX;02/02/2016 00:00;;-21.37;-61.763") // 3: unknown type -> OTHER, empty VMA
            append("\r\n")
            append("12004;ETT;03/03/2017 00:00;50;+49.0") // 4: 5 columns -> skipped
            append("\r\n")
            append("12005;ETT;03/03/2017 00:00;50;abc;+2.0") // 5: bad latitude -> skipped
            append("\r\n")
            append(";ETT;03/03/2017 00:00;50;+49.0;+2.0") // 6: empty number -> skipped
            append("\r\n")
            append("12008;ETT;04/04/2018 00:00;90;+49.5;+3.5;") // 7: trailing separator
            append("\r\n")
            append("12009;ETFR;05/05/2019 00:00;80;+43,3;+5,4") // 8: comma decimals
            append("\r\n")
            append("\r\n")
        }

        val result = OfficialRadarParser.parse(csv)

        assertEquals(8, result.totalRows)
        assertEquals(5, result.radars.size)
        assertEquals(3, result.skipped)
        assertEquals(result.totalRows, result.radars.size + result.skipped)

        // 1: ETF row with + coordinates and VMA
        val r1 = result.radars[0]
        assertEquals("12001", r1.number)
        assertEquals(RadarKind.ETD, r1.kind)
        assertEquals("ETD", r1.rawKind)
        assertEquals("31/10/2011 00:00", r1.commissionedRaw)
        assertEquals(70, r1.vmaKmh)
        assertEquals(45.361, r1.lat, 1e-9)
        assertEquals(4.2526, r1.lon, 1e-9)

        // 2: NA VMA
        val r2 = result.radars[1]
        assertEquals("12002", r2.number)
        assertEquals(RadarKind.ETF, r2.kind)
        assertNull(r2.vmaKmh)

        // 3: typo'd type -> OTHER, raw kind preserved, negative coordinates
        val r3 = result.radars[2]
        assertEquals("12003", r3.number)
        assertEquals(RadarKind.OTHER, r3.kind)
        assertEquals("ETX", r3.rawKind)
        assertNull(r3.vmaKmh)
        assertEquals(-21.37, r3.lat, 1e-9)
        assertEquals(-61.763, r3.lon, 1e-9)

        // 7: trailing separator still parses
        val r4 = result.radars[3]
        assertEquals("12008", r4.number)
        assertEquals(90, r4.vmaKmh)
        assertEquals(49.5, r4.lat, 1e-9)
        assertEquals(3.5, r4.lon, 1e-9)

        // 8: comma decimal separator
        val r5 = result.radars[4]
        assertEquals("12009", r5.number)
        assertEquals(RadarKind.ETFR, r5.kind)
        assertEquals(43.3, r5.lat, 1e-9)
        assertEquals(5.4, r5.lon, 1e-9)
    }

    @Test
    fun parse_byKind_alwaysListsEveryKindWithCounts() {
        val csv = listOf(
            header,
            "1001;ETD;01/01/2020 00:00;50;+48.0;+2.0",
            "1002;ETD;01/01/2020 00:00;50;+48.1;+2.1",
            "1003;ETT;01/01/2020 00:00;80;+48.2;+2.2",
            "1004;ZZZ;01/01/2020 00:00;NA;+48.3;+2.3"
        ).joinToString("\n")

        val result = OfficialRadarParser.parse(csv)

        assertEquals(RadarKind.entries.size, result.byKind.size)
        for (kind in RadarKind.entries) {
            assertTrue("missing kind $kind", result.byKind.containsKey(kind))
        }
        assertEquals(2, result.byKind[RadarKind.ETD])
        assertEquals(1, result.byKind[RadarKind.ETT])
        assertEquals(1, result.byKind[RadarKind.OTHER])
        assertEquals(0, result.byKind[RadarKind.ETF])
        assertEquals(0, result.byKind[RadarKind.ETFR])
        assertEquals(0, result.byKind[RadarKind.ETPN])
        assertEquals(0, result.byKind[RadarKind.ETVM])
        assertEquals(0, result.byKind[RadarKind.ETU])
        assertEquals(4, result.byKind.values.sum())
    }

    @Test
    fun parse_latin1Bytes_lossyHeaderDecodedAndRecognised() {
        // "Numéro" in ISO-8859-1: 0xE9 is invalid UTF-8, so decode() must fall back to Latin-1.
        val bytes = ("$header\n" +
            "13001;ETVM;01/06/2019 00:00;50;+47.0;+3.0\n" +
            "13002;ETPN;01/06/2019 00:00;NA;+47.5;-1.5\n").toByteArray(Charset.forName("ISO-8859-1"))

        val result = OfficialRadarParser.parseBytes(bytes)

        assertEquals(2, result.totalRows)
        assertEquals(2, result.radars.size)
        assertEquals(0, result.skipped)
        assertEquals(RadarKind.ETVM, result.radars[0].kind)
        assertEquals(RadarKind.ETPN, result.radars[1].kind)
        assertNull(result.radars[1].vmaKmh)
        assertEquals(-1.5, result.radars[1].lon, 1e-9)
    }

    @Test
    fun parse_stream_usesGivenCharset() {
        val text = "\uFEFF$header\r\n14001;ETU;01/01/2021 00:00;50;+43.5;+6.5\r\n"
        val result = OfficialRadarParser.parseStream(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

        assertEquals(1, result.radars.size)
        assertEquals(RadarKind.ETU, result.radars[0].kind)
        assertEquals(43.5, result.radars[0].lat, 1e-9)
        assertEquals(6.5, result.radars[0].lon, 1e-9)
    }

    @Test
    fun parse_utf8BomBytes_headerRecognised() {
        val text = "\uFEFF$header\n15001;ETT;01/01/2022 00:00;90;+48.5;+2.5\n"
        val result = OfficialRadarParser.parseBytes(text.toByteArray(Charsets.UTF_8))

        assertEquals(1, result.totalRows)
        assertEquals(1, result.radars.size)
        assertEquals("15001", result.radars[0].number)
    }

    @Test
    fun parse_noHeaderFirstLineIsData() {
        val csv = "12001;ETD;31/10/2011 00:00;70;+45.361;+4.2526\n" +
            "12002;ETF;01/01/2015 00:00;NA;+48.0;+2.0"

        val result = OfficialRadarParser.parse(csv)

        assertEquals(2, result.totalRows)
        assertEquals(2, result.radars.size)
        assertEquals(0, result.skipped)
        assertEquals(RadarKind.ETD, result.radars[0].kind)
        assertEquals(RadarKind.ETF, result.radars[1].kind)
    }

    @Test
    fun parse_reorderedHeaderColumns_followHeaderNames() {
        val csv = "Latitude;Longitude;Numéro de radar;Type de radar;Date de mise en service;VMA\n" +
            "+48.86;+2.35;16001;ETF;01/01/2020 00:00;50"

        val result = OfficialRadarParser.parse(csv)

        assertEquals(1, result.radars.size)
        val r = result.radars[0]
        assertEquals("16001", r.number)
        assertEquals(RadarKind.ETF, r.kind)
        assertEquals(48.86, r.lat, 1e-9)
        assertEquals(2.35, r.lon, 1e-9)
        assertEquals(50, r.vmaKmh)
    }

    @Test
    fun parse_emptyAndHeaderOnly_yieldZeroRows() {
        val empty = OfficialRadarParser.parse("")
        assertEquals(0, empty.totalRows)
        assertEquals(0, empty.radars.size)
        assertEquals(0, empty.skipped)

        val headerOnly = OfficialRadarParser.parse("$header\n\n   \n")
        assertEquals(0, headerOnly.totalRows)
        assertEquals(0, headerOnly.radars.size)
        assertEquals(0, headerOnly.skipped)
        assertEquals(RadarKind.entries.size, headerOnly.byKind.size)
    }

    @Test
    fun parse_outOfRangeCoordinates_areSkipped() {
        val csv = listOf(
            header,
            "17001;ETT;01/01/2020 00:00;80;+95.0;+2.0", // latitude out of range
            "17002;ETT;01/01/2020 00:00;80;+48.0;+200.0", // longitude out of range
            "17003;ETT;01/01/2020 00:00;80;+48.0;+2.0" // valid
        ).joinToString("\n")

        val result = OfficialRadarParser.parse(csv)

        assertEquals(3, result.totalRows)
        assertEquals(1, result.radars.size)
        assertEquals(2, result.skipped)
        assertEquals("17003", result.radars[0].number)
    }

    // ---------------------------------------------------------------------------------------
    // Radar types / section control mapping
    // ---------------------------------------------------------------------------------------

    @Test
    fun parse_textualRadarTypes_mapToEveryKindForgivingly() {
        val csv = listOf(
            header,
            "20001;Radar fixe;01/01/2020 00:00;80;+48.0;+2.0",
            "20002;Radar de section;01/01/2020 00:00;130;+48.1;+2.1",
            "20003;Radar discriminant;01/01/2020 00:00;90;+48.2;+2.2",
            "20004;Radar double sens;01/01/2020 00:00;80;+48.3;+2.3",
            "20005;Radar tourelle;01/01/2020 00:00;80;+48.4;+2.4",
            "20006;Radar feu rouge;01/01/2020 00:00;NA;+48.5;+2.5",
            "20007;Radar passage à niveau;01/01/2020 00:00;NA;+48.6;+2.6",
            "20008;Radar passage véhicules;01/01/2020 00:00;80;+48.7;+2.7"
        ).joinToString("\n")

        val result = OfficialRadarParser.parse(csv)

        assertEquals(8, result.totalRows)
        assertEquals(8, result.radars.size)
        assertEquals(0, result.skipped)
        assertEquals(RadarKind.ETF, result.radars[0].kind)
        assertEquals(RadarKind.ETVM, result.radars[1].kind)
        assertEquals(RadarKind.ETD, result.radars[2].kind)
        assertEquals(RadarKind.ETT, result.radars[3].kind)
        assertEquals(RadarKind.ETT, result.radars[4].kind)
        assertEquals(RadarKind.ETFR, result.radars[5].kind)
        assertEquals(RadarKind.ETPN, result.radars[6].kind)
        assertEquals(RadarKind.OTHER, result.radars[7].kind)

        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[0]))
        assertEquals(AlertType.SECTION_CONTROL, OfficialRadarParser.alertTypeFor(result.radars[1]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[2]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[3]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[4]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[5]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[6]))
        assertEquals(AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(result.radars[7]))
    }

    @Test
    fun alertTypeFor_mapsSectionAndMobileCameras() {
        for (raw in listOf("ETVM", "etvm", "Radar de section", "radar de section", "Section", "SECTION_CONTROL", "Radar vitesse moyenne")) {
            assertEquals("raw=$raw", AlertType.SECTION_CONTROL, OfficialRadarParser.alertTypeFor(raw))
        }
        for (raw in listOf("Radar mobile", "RADAR_MOBILE", "mobile camera", "MOBILE_CAMERA")) {
            assertEquals("raw=$raw", AlertType.MOBILE_CAMERA, OfficialRadarParser.alertTypeFor(raw))
        }
        for (raw in listOf(null, "", "ETF", "ETD", "ETT", "ETU", "ETFR", "ETPN", "Radar fixe", "Radar discriminant", "Radar tourelle", "Radar double sens", "Radar passage véhicules")) {
            assertEquals("raw=$raw", AlertType.FIXED_CAMERA, OfficialRadarParser.alertTypeFor(raw))
        }
    }

    @Test
    fun alertType_sectionControl_isCameraWireCodeAndNotReportable() {
        val type = AlertType.SECTION_CONTROL
        assertEquals("SECTION_CONTROL", type.code)
        assertEquals("SECTION_CONTROL", type.wireCode)
        assertEquals("Average speed camera", type.label)
        assertEquals(AlertCategory.CAMERA, type.category)
        assertFalse(type.reportable)
        assertFalse(type in AlertType.reportableTypes)
        assertEquals(type, AlertType.fromWire("SECTION_CONTROL"))
        assertEquals(type, AlertType.fromWire("section_control"))
        assertEquals(type, AlertType.fromWire("Radar de section"))
        assertEquals(type, AlertType.fromWire("RADAR_DE_SECTION"))
        assertEquals(type, AlertType.fromWire("section"))
        assertEquals(AlertType.MOBILE_CAMERA, AlertType.fromWire("MOBILE_CAMERA"))
        assertEquals(AlertType.FIXED_CAMERA, AlertType.fromWire("FIXED_CAMERA"))
        assertEquals(AlertType.POLICE_HIDING, AlertType.fromWire("POLICE_MOBILE"))
    }

    @Test
    fun realAsset_etvmRowsMapToSectionControl() {
        val csvFile = File("src/main/assets/data/radars-fixes-france.csv")
        assertTrue("bundled asset not found at ${csvFile.absolutePath}", csvFile.isFile)

        val result = OfficialRadarParser.parseBytes(csvFile.readBytes())
        val sections = result.radars.filter { OfficialRadarParser.alertTypeFor(it) == AlertType.SECTION_CONTROL }

        assertEquals(66, sections.size)
        assertTrue(sections.all { it.kind == RadarKind.ETVM })
        assertEquals(result.radars.size - 66, result.radars.count { OfficialRadarParser.alertTypeFor(it) == AlertType.FIXED_CAMERA })
        assertEquals(0, result.radars.count { OfficialRadarParser.alertTypeFor(it) == AlertType.MOBILE_CAMERA })
    }

    // ---------------------------------------------------------------------------------------
    // filterMetropole
    // ---------------------------------------------------------------------------------------

    @Test
    fun filterMetropole_keepsOnlyMetropolitanBounds_inclusive() {
        val bounds = OfficialRadarParser.METROPOLE_BOUNDS
        assertEquals(41.0, bounds.minLat, 0.0)
        assertEquals(51.5, bounds.maxLat, 0.0)
        assertEquals(-5.5, bounds.minLon, 0.0)
        assertEquals(10.0, bounds.maxLon, 0.0)

        val radars = listOf(
            radar("paris", lat = 48.8566, lon = 2.3522),
            radar("corse", lat = 41.9, lon = 8.7),
            radar("guadeloupe", lat = 16.25, lon = -61.55), // overseas: out
            radar("reunion", lat = -21.1, lon = 55.5), // overseas: out
            radar("minEdge", lat = 41.0, lon = -5.5), // inclusive lower corner
            radar("maxEdge", lat = 51.5, lon = 10.0), // inclusive upper corner
            radar("northOut", lat = 51.500001, lon = 2.0),
            radar("westOut", lat = 48.0, lon = -5.500001)
        )

        val kept = OfficialRadarParser.filterMetropole(radars)

        assertEquals(listOf("paris", "corse", "minEdge", "maxEdge"), kept.map { it.number })
    }

    @Test
    fun filterMetropole_emptyList_returnsEmpty() {
        assertTrue(OfficialRadarParser.filterMetropole(emptyList()).isEmpty())
    }

    // ---------------------------------------------------------------------------------------
    // Real bundled asset
    // ---------------------------------------------------------------------------------------

    @Test
    fun realAsset_parsesEveryRowWithExpectedKindCounts() {
        val csvFile = File("src/main/assets/data/radars-fixes-france.csv")
        assertTrue("bundled asset not found at ${csvFile.absolutePath}", csvFile.isFile)

        val result = OfficialRadarParser.parseBytes(csvFile.readBytes())

        assertEquals(3309, result.totalRows)
        assertEquals(3309, result.radars.size)
        assertEquals(0, result.skipped)
        assertEquals(3309, result.byKind.values.sum())

        assertEquals(1492, result.byKind[RadarKind.ETT])
        assertEquals(605, result.byKind[RadarKind.ETF])
        assertEquals(554, result.byKind[RadarKind.ETD])
        assertEquals(496, result.byKind[RadarKind.ETFR])
        assertEquals(69, result.byKind[RadarKind.ETPN])
        assertEquals(66, result.byKind[RadarKind.ETVM])
        assertEquals(27, result.byKind[RadarKind.ETU])
        assertEquals(0, result.byKind[RadarKind.OTHER])

        val first = result.radars.first()
        assertEquals("12001", first.number)
        assertEquals(RadarKind.ETD, first.kind)
        assertEquals("31/10/2011 00:00", first.commissionedRaw)
        assertEquals(70, first.vmaKmh)
        assertEquals(45.361, first.lat, 1e-9)
        assertEquals(4.2526, first.lon, 1e-9)

        // Every radar has a distinct number and a plausible French coordinate.
        assertEquals(3309, result.radars.map { it.number }.toSet().size)
        assertTrue(result.radars.all { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 })

        // 678 rows carry NA VMA in this snapshot.
        assertEquals(678, result.radars.count { it.vmaKmh == null })
        // 103 rows are outside metropolitan France (overseas departments).
        val metropole = OfficialRadarParser.filterMetropole(result.radars)
        assertEquals(3206, metropole.size)
        assertEquals(103, result.radars.size - metropole.size)
    }

    // ---------------------------------------------------------------------------------------
    // Attribution + metadata helpers (pure JVM, no Android)
    // ---------------------------------------------------------------------------------------

    @Test
    fun attribute_normalisesAndFallsBack() {
        assertEquals(OFFICIAL_RADAR_ATTRIBUTION, OfficialRadarParser.attribute(null))
        assertEquals(OFFICIAL_RADAR_ATTRIBUTION, OfficialRadarParser.attribute("   "))
        assertEquals(
            "Source : Ministère de l'Intérieur / data.gouv.fr — Licence Ouverte 2.0",
            OfficialRadarParser.attribute("Source : Ministère de l\u2019Intérieur / data.gouv.fr — Licence Ouverte 2.0")
        )
        assertEquals("A B", OfficialRadarParser.attribute("  A \t\n B  "))
    }

    @Test
    fun radarDatasetLabel_usesUpdatedDateOrFallsBack() {
        assertEquals(
            "Radars fixes — France (mise à jour 2025-12-30)",
            radarDatasetLabel(RadarDatasetMeta(updated = "2025-12-30T13:51:11.725000+00:00"))
        )
        assertEquals(
            "Radars fixes — France (mise à jour 2026-01-02)",
            radarDatasetLabel(RadarDatasetMeta(fetchedAt = "2026-01-02T10:00:00.000Z"))
        )
        assertEquals("Radars fixes — France", radarDatasetLabel(RadarDatasetMeta()))
        assertEquals("", isoDatePart("not a date"))
        assertEquals("", isoDatePart(null))
        assertEquals("2025-12-30", isoDatePart("2025-12-30"))
    }

    @Test
    fun realMetaAsset_isParsedConsistentlyWithCsv() {
        val csvFile = File("src/main/assets/data/radars-fixes-france.csv")
        val metaFile = File("src/main/assets/data/radars-fixes-france.meta.json")
        assertTrue("bundled meta not found at ${metaFile.absolutePath}", metaFile.isFile)

        val meta: RadarDatasetMeta = RadarDatasetMetaCodec.parse(metaFile.readText(Charsets.UTF_8))

        assertEquals("Liste des radars fixes en France", meta.title)
        assertEquals("data.gouv.fr", meta.source)
        assertEquals("lov2", meta.license)
        assertEquals("2025-12-30T13:51:11.725000+00:00", meta.updated)
        assertEquals(169819L, meta.bytes)
        assertTrue(meta.resourceUrl.startsWith("https://static.data.gouv.fr/"))
        assertTrue(meta.datasetUrl.contains("liste-des-radars-fixes-en-france"))
        assertEquals(sha256Hex(csvFile.readBytes()), meta.sha256)
        assertNotNull(meta.attribution)
        assertFalse(meta.attribution.isBlank())

        assertEquals("Radars fixes — France (mise à jour 2025-12-30)", radarDatasetLabel(meta))
        assertEquals(OFFICIAL_RADAR_ATTRIBUTION, radarAttribution(meta))
        assertEquals(
            "Source : Ministère de l'Intérieur / data.gouv.fr — Licence Ouverte 2.0",
            OfficialRadarParser.attribute(meta.attribution)
        )

        // Metadata codec round-trip keeps every field.
        val again = RadarDatasetMetaCodec.parse(RadarDatasetMetaCodec.toJson(meta))
        assertEquals(meta, again)
        assertEquals(RadarDatasetMeta(), RadarDatasetMetaCodec.parse(null))
        assertEquals(RadarDatasetMeta(), RadarDatasetMetaCodec.parse("{not json"))
    }

    @Test
    fun livenseAndConstants_areExact() {
        assertEquals(
            "Source : Ministère de l'Intérieur / data.gouv.fr — Licence Ouverte 2.0",
            OFFICIAL_RADAR_ATTRIBUTION
        )
        assertEquals("© OpenStreetMap contributors (ODbL)", OSM_ATTRIBUTION)
        assertEquals(
            "OpenFreeMap / OpenMapTiles © OpenStreetMap contributors",
            MAPLIBRE_STYLE_ATTRIBUTION
        )
    }

    @Test
    fun radar_helpers_areAvailableOnParsedRows() {
        val parsed = OfficialRadarParser.parse("$header\n18001;ETT;01/01/2020 00:00;80;+48.8566;+2.3522")
        val radar = parsed.radars.single()
        assertEquals("official:18001", radar.id)
        assertEquals(LatLon(48.8566, 2.3522), radar.latLon)
    }
}
