package com.radarway.app.data

import com.radarway.app.core.AlertSound
import com.radarway.app.core.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [AppSettings.toJson] / [settingsFromJson] (uses the `org.json` JVM library
 * added as a test dependency, the same API Android provides at runtime).
 */
class SettingsCodecTest {

    private fun customSettings(): AppSettings = AppSettings(
        beepEnabled = false,
        beepDistanceMeters = 350,
        beepRepeatSeconds = 25,
        vibrationEnabled = false,
        redDistanceMeters = 150,
        orangeDistanceMeters = 400,
        yellowDistanceMeters = 900,
        greenDistanceMeters = 1800,
        perAlertBeep = mapOf("police_hiding" to true, "speed_camera" to false),
        perAlertSound = mapOf(
            "police_hiding" to AlertSound.SIREN,
            "speed_camera" to AlertSound.HIGH_PITCH,
            "hazard" to AlertSound.SILENT
        ),
        sabreEnabled = false,
        sabrePluginPackage = "com.example.sabre.plugin",
        sabreEnabledSources = setOf("waze", "gmaps", "coyote"),
        fetchIntervalSeconds = 45,
        followDriver = false,
        showOfficialRadars = false,
        showSabreAlerts = false
    )

    @Test
    fun roundTrip_allNonDefaultFieldsSurvive() {
        val original = customSettings()
        // Guard against accidentally testing defaults.
        assertTrue(original != AppSettings())

        val decoded = settingsFromJson(original.toJson())

        assertEquals(original, decoded)
        assertEquals(false, decoded.beepEnabled)
        assertEquals(350, decoded.beepDistanceMeters)
        assertEquals(25, decoded.beepRepeatSeconds)
        assertEquals(false, decoded.vibrationEnabled)
        assertEquals(150, decoded.redDistanceMeters)
        assertEquals(400, decoded.orangeDistanceMeters)
        assertEquals(900, decoded.yellowDistanceMeters)
        assertEquals(1800, decoded.greenDistanceMeters)
        assertEquals(mapOf("police_hiding" to true, "speed_camera" to false), decoded.perAlertBeep)
        assertEquals(
            mapOf(
                "police_hiding" to AlertSound.SIREN,
                "speed_camera" to AlertSound.HIGH_PITCH,
                "hazard" to AlertSound.SILENT
            ),
            decoded.perAlertSound
        )
        assertEquals(false, decoded.sabreEnabled)
        assertEquals("com.example.sabre.plugin", decoded.sabrePluginPackage)
        assertEquals(setOf("waze", "gmaps", "coyote"), decoded.sabreEnabledSources)
        assertEquals(45, decoded.fetchIntervalSeconds)
        assertEquals(false, decoded.followDriver)
        assertEquals(false, decoded.showOfficialRadars)
        assertEquals(false, decoded.showSabreAlerts)
    }

    @Test
    fun roundTrip_defaultSettingsSurvive() {
        val defaults = AppSettings()
        assertEquals(defaults, settingsFromJson(defaults.toJson()))
    }

    @Test
    fun roundTrip_explicitNullPluginAndEmptyMaps() {
        val settings = AppSettings(
            sabrePluginPackage = null,
            perAlertBeep = emptyMap(),
            perAlertSound = emptyMap(),
            sabreEnabledSources = emptySet()
        )
        // sabrePluginPackage = null must not crash and must come back as null.
        val decoded = settingsFromJson(settings.toJson())
        assertNull(decoded.sabrePluginPackage)
        assertTrue(decoded.perAlertBeep.isEmpty())
        assertTrue(decoded.perAlertSound.isEmpty())
        assertTrue(decoded.sabreEnabledSources.isEmpty())
    }

    @Test
    fun encodedJson_isAnObjectWithExpectedKeys() {
        val json = customSettings().toJson()
        assertTrue(json.trim().startsWith("{"))
        assertTrue(json.contains("\"beepEnabled\":false"))
        assertTrue(json.contains("\"sabrePluginPackage\":\"com.example.sabre.plugin\""))
        assertTrue(json.contains("\"perAlertSound\""))
        assertTrue(json.contains("\"SIREN\""))
    }

    @Test
    fun decode_corruptJson_returnsDefaults() {
        assertEquals(AppSettings(), settingsFromJson("{not valid json"))
        assertEquals(AppSettings(), settingsFromJson("hello"))
        assertEquals(AppSettings(), settingsFromJson("[1,2,3]"))
        assertEquals(AppSettings(), settingsFromJson("{\"beepEnabled\":true,\"truncated\":\""))
    }

    @Test
    fun decode_emptyAndNull_returnsDefaults() {
        assertEquals(AppSettings(), settingsFromJson(null))
        assertEquals(AppSettings(), settingsFromJson(""))
        assertEquals(AppSettings(), settingsFromJson("   "))
    }

    @Test
    fun decode_unknownKeys_areIgnored() {
        val json = "{\"beepEnabled\":false,\"someFutureKey\":123,\"nested\":{\"a\":1}}"
        val decoded = settingsFromJson(json)
        assertFalse(decoded.beepEnabled)
        assertEquals(AppSettings().beepDistanceMeters, decoded.beepDistanceMeters)
    }

    @Test
    fun decode_partialJson_keepsDefaultsForMissingFields() {
        val decoded = settingsFromJson("{\"beepDistanceMeters\":420}")
        val defaults = AppSettings()
        assertEquals(420, decoded.beepDistanceMeters)
        assertEquals(defaults.beepEnabled, decoded.beepEnabled)
        assertEquals(defaults.beepRepeatSeconds, decoded.beepRepeatSeconds)
        assertEquals(defaults.vibrationEnabled, decoded.vibrationEnabled)
        assertEquals(defaults.redDistanceMeters, decoded.redDistanceMeters)
        assertEquals(defaults.orangeDistanceMeters, decoded.orangeDistanceMeters)
        assertEquals(defaults.yellowDistanceMeters, decoded.yellowDistanceMeters)
        assertEquals(defaults.greenDistanceMeters, decoded.greenDistanceMeters)
        assertEquals(defaults.sabreEnabled, decoded.sabreEnabled)
        assertEquals(defaults.sabreEnabledSources, decoded.sabreEnabledSources)
        assertEquals(defaults.fetchIntervalSeconds, decoded.fetchIntervalSeconds)
        assertEquals(defaults.followDriver, decoded.followDriver)
        assertEquals(defaults.showOfficialRadars, decoded.showOfficialRadars)
        assertEquals(defaults.showSabreAlerts, decoded.showSabreAlerts)
    }

    @Test
    fun decode_wrongTypes_fallBackToDefaults() {
        val json = "{\"beepEnabled\":\"not-a-bool\",\"beepDistanceMeters\":\"abc\",\"followDriver\":42,\"sabrePluginPackage\":123}"
        val defaults = AppSettings()
        val decoded = settingsFromJson(json)
        assertEquals(defaults.beepEnabled, decoded.beepEnabled)
        assertEquals(defaults.beepDistanceMeters, decoded.beepDistanceMeters)
        assertEquals(defaults.followDriver, decoded.followDriver)
        // Non-string, non-null plugin value is coerced to text rather than dropped silently.
        assertEquals("123", decoded.sabrePluginPackage)
    }

    @Test
    fun decode_unknownSoundName_fallsBackToClassicBeep() {
        val json = "{\"perAlertSound\":{\"police_hiding\":\"NO_SUCH_SOUND\",\"speed_camera\":\"SIREN\"}}"
        val decoded = settingsFromJson(json)
        assertEquals(AlertSound.CLASSIC_BEEP, decoded.perAlertSound["police_hiding"])
        assertEquals(AlertSound.SIREN, decoded.perAlertSound["speed_camera"])
        assertEquals(2, decoded.perAlertSound.size)
    }

    @Test
    fun decode_soundNames_areTrimmedBeforeLookup() {
        val json = "{\"perAlertSound\":{\"police_hiding\":\"  ALARM  \"}}"
        val decoded = settingsFromJson(json)
        assertEquals(AlertSound.ALARM, decoded.perAlertSound["police_hiding"])
    }

    @Test
    fun decode_nonStringSoundValues_areDropped() {
        val json = "{\"perAlertSound\":{\"police_hiding\":true,\"speed_camera\":\"SIREN\",\"hazard\":null}}"
        val decoded = settingsFromJson(json)
        assertEquals(mapOf("speed_camera" to AlertSound.SIREN), decoded.perAlertSound)
    }

    @Test
    fun decode_perAlertBeep_toleratesBooleanStringsAndSkipsInvalid() {
        val json = "{\"perAlertBeep\":{\"a\":true,\"b\":\"false\",\"c\":\"yes\",\"d\":null,\"\":true,\"e\":1}}"
        val decoded = settingsFromJson(json)
        assertEquals(mapOf("a" to true, "b" to false), decoded.perAlertBeep)
    }

    @Test
    fun decode_sources_dropsNonStringsAndBlanks() {
        val json = "{\"sabreEnabledSources\":[\"waze\",\"\",\"  \",\"gmaps\",42,null]}"
        val decoded = settingsFromJson(json)
        assertEquals(setOf("waze", "gmaps"), decoded.sabreEnabledSources)
    }

    @Test
    fun decode_blankPluginPackage_isNull() {
        assertEquals(null, settingsFromJson("{\"sabrePluginPackage\":\"   \"}").sabrePluginPackage)
        assertEquals(null, settingsFromJson("{\"sabrePluginPackage\":\"\"}").sabrePluginPackage)
    }

    @Test
    fun decode_stringEncodedNumbersAndBooleans_areAccepted() {
        val json = "{\"beepEnabled\":\"false\",\"beepDistanceMeters\":\"600\",\"fetchIntervalSeconds\":\"60\"}"
        val decoded = settingsFromJson(json)
        assertFalse(decoded.beepEnabled)
        assertEquals(600, decoded.beepDistanceMeters)
        assertEquals(60, decoded.fetchIntervalSeconds)
    }

    @Test
    fun trafficAwareAndEtaCalibration_roundTrip() {
        val original = AppSettings(trafficAwareRouting = false, etaFactor = 1.12, etaSamples = 7)
        val decoded = settingsFromJson(original.toJson())
        assertEquals(original, decoded)
        assertEquals(false, decoded.trafficAwareRouting)
        assertEquals(1.12, decoded.etaFactor, 1e-9)
        assertEquals(7, decoded.etaSamples)
        assertEquals(true, AppSettings().trafficAwareRouting)
    }

    @Test
    fun settingsCodecObject_matchesTopLevelFunctions() {
        val settings = customSettings()
        assertEquals(settings.toJson(), SettingsCodec.encode(settings))
        assertEquals(settings, SettingsCodec.decode(SettingsCodec.encode(settings)))
        assertEquals(AppSettings(), SettingsCodec.decode("garbage"))
    }

    @Test
    fun perAlertSound_coversEveryEnumValue() {
        val all = AlertSound.entries.associate { "type_${it.name}" to it }
        val decoded = settingsFromJson(AppSettings(perAlertSound = all).toJson())
        assertEquals(all, decoded.perAlertSound)
    }

    @Test
    fun updateCheckUrl_legacyForkUrlInStoredSettingsFallsBackToTheCurrentDefault() {
        // Settings saved by builds up to 0.17-hotfix-2 carry the old fork repository URL, which
        // is private: the update check failed until the stored URL is migrated.
        val legacy = """{"updateCheckUrl":"https://api.github.com/repos/snassyyyVLR/RadarWay-Reskin/releases/latest"}"""
        val decoded = settingsFromJson(legacy)
        assertEquals(AppSettings.DEFAULT_UPDATE_CHECK_URL, decoded.updateCheckUrl)

        val manual = """{"updateCheckUrl":"https://example.com/releases/latest"}"""
        assertEquals("https://example.com/releases/latest", settingsFromJson(manual).updateCheckUrl)

        assertEquals(
            AppSettings.DEFAULT_UPDATE_CHECK_URL,
            settingsFromJson("""{"updateCheckUrl":"  "}""").updateCheckUrl
        )
    }

    @Test
    fun updateCheckUrl_defaultPointsAtTheMainRadarWayRepository() {
        assertTrue(AppSettings.DEFAULT_UPDATE_CHECK_URL.contains("/repos/snassyyyVLR/RadarWay/"))
        assertFalse(AppSettings.DEFAULT_UPDATE_CHECK_URL.contains("RadarWay-Reskin"))
    }

    @Test
    fun fuelPrices_roundTripAndDefaults() {
        val defaults = AppSettings()
        assertEquals(6, defaults.fuelTypesEnabled.size)
        assertTrue(defaults.fuelPriceOnMap)
        assertEquals(3, defaults.fuelLongTripHours)

        val custom = AppSettings(
            fuelTypesEnabled = setOf("gazole", "e85"),
            fuelPriceOnMap = false,
            fuelLongTripHours = 6
        )
        val decoded = settingsFromJson(custom.toJson())
        assertEquals(setOf("gazole", "e85"), decoded.fuelTypesEnabled)
        assertFalse(decoded.fuelPriceOnMap)
        assertEquals(6, decoded.fuelLongTripHours)
    }

    @Test
    fun fuelTypes_missingKeyKeepsAllEnabled_unknownCodesIgnored_emptyStaysEmpty() {
        // Settings written before 0.21 have no fuel key at all.
        assertEquals(AppSettings().fuelTypesEnabled, settingsFromJson("""{"beepEnabled":true}""").fuelTypesEnabled)
        // Unknown codes are dropped; an explicit empty list means "no fuel selected".
        val unknown = settingsFromJson("""{"fuelTypesEnabled":["gazole","diesel","SP95","bogus"]}""")
        assertEquals(setOf("gazole", "sp95"), unknown.fuelTypesEnabled)
        assertTrue(settingsFromJson("""{"fuelTypesEnabled":[]}""").fuelTypesEnabled.isEmpty())
    }

    @Test
    fun fuelLongTripHours_isClampedToOneToTwelve() {
        assertEquals(1, settingsFromJson("""{"fuelLongTripHours":-4}""").fuelLongTripHours)
        assertEquals(1, settingsFromJson("""{"fuelLongTripHours":0}""").fuelLongTripHours)
        assertEquals(12, settingsFromJson("""{"fuelLongTripHours":99}""").fuelLongTripHours)
        assertEquals(3, settingsFromJson("""{"fuelLongTripHours":"abc"}""").fuelLongTripHours)
    }

    @Test
    fun vehicleProfile_roundTripAndDefaults() {
        val defaults = AppSettings()
        assertEquals("car", defaults.vehicleType)
        assertEquals("auto", defaults.vehicleProfile.costing)
        assertFalse(defaults.vehicleHazmat)

        val truck = AppSettings(
            vehicleType = "truck",
            vehicleHeightM = 4.2,
            vehicleWidthM = 2.6,
            vehicleLengthM = 16.5,
            vehicleWeightT = 26.0,
            vehicleAxleLoadT = 12.0,
            vehicleAxleCount = 4,
            vehicleHazmat = true
        )
        val decoded = settingsFromJson(truck.toJson())
        assertEquals("truck", decoded.vehicleType)
        assertEquals(4.2, decoded.vehicleHeightM, 1e-9)
        assertEquals(2.6, decoded.vehicleWidthM, 1e-9)
        assertEquals(16.5, decoded.vehicleLengthM, 1e-9)
        assertEquals(26.0, decoded.vehicleWeightT, 1e-9)
        assertEquals(12.0, decoded.vehicleAxleLoadT, 1e-9)
        assertEquals(4, decoded.vehicleAxleCount)
        assertTrue(decoded.vehicleHazmat)
        val profile = decoded.vehicleProfile
        assertEquals(com.radarway.app.core.VehicleType.TRUCK, profile.type)
        assertEquals("truck", profile.costing)
        assertTrue(profile.usesTruckDimensions)
        assertTrue(profile.hazmat)
    }

    @Test
    fun vehicleSettings_areClampedAndForgiving() {
        val wild = settingsFromJson(
            """{"vehicleType":"spaceship","vehicleHeightM":99,"vehicleWidthM":0.1,"vehicleLengthM":-5,""" +
                """"vehicleWeightT":500,"vehicleAxleLoadT":-1,"vehicleAxleCount":99,"vehicleHazmat":"yes"}"""
        )
        // Unknown vehicle type → car; out-of-range numbers clamped to the bounds.
        assertEquals("car", wild.vehicleType)
        assertEquals(com.radarway.app.core.VehicleProfile.MAX_HEIGHT_M, wild.vehicleHeightM, 1e-9)
        assertEquals(com.radarway.app.core.VehicleProfile.MIN_WIDTH_M, wild.vehicleWidthM, 1e-9)
        assertEquals(com.radarway.app.core.VehicleProfile.MIN_LENGTH_M, wild.vehicleLengthM, 1e-9)
        assertEquals(com.radarway.app.core.VehicleProfile.MAX_WEIGHT_T, wild.vehicleWeightT, 1e-9)
        assertEquals(com.radarway.app.core.VehicleProfile.MIN_AXLE_LOAD_T, wild.vehicleAxleLoadT, 1e-9)
        assertEquals(com.radarway.app.core.VehicleProfile.MAX_AXLE_COUNT, wild.vehicleAxleCount)
        assertFalse(wild.vehicleHazmat)

        val bus = settingsFromJson("""{"vehicleType":"BUS"}""")
        assertEquals("bus", bus.vehicleType)
        assertEquals("bus", bus.vehicleProfile.costing)
    }
}
