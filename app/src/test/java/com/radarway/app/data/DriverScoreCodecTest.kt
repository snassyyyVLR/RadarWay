package com.radarway.app.data

import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileColors
import com.radarway.app.core.DriverScoreData
import com.radarway.app.core.ScoredTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [DriverScoreData.toJson] / [driverScoreFromJson] (uses the `org.json` JVM
 * library added as a test dependency, the same API Android provides at runtime).
 */
class DriverScoreCodecTest {

    private fun fullData(): DriverScoreData = DriverScoreData(
        profiles = listOf(
            DriverProfile("p-alex", "Alex", 0xFF1E88E5.toInt()),
            DriverProfile("p-sam", "Sam", 0xFFE53935.toInt())
        ),
        currentProfileId = "p-sam",
        trips = listOf(
            ScoredTrip(
                id = "t-1",
                profileId = "p-alex",
                startedAtMs = 1_700_000_000_000L,
                endedAtMs = 1_700_001_800_000L,
                distanceMeters = 12345.5,
                movingSeconds = 1620.25,
                score = 87,
                overspeedSeconds = 12.5,
                overspeedExcessKmhSeconds = 45.75,
                harshAccelerations = 2,
                harshBrakings = 1,
                harshCorners = 3
            ),
            ScoredTrip(
                id = "t-2",
                profileId = "p-sam",
                startedAtMs = 1_700_010_000_000L,
                endedAtMs = 1_700_010_600_000L,
                distanceMeters = 0.0,
                movingSeconds = 0.1,
                score = 100,
                overspeedSeconds = 0.5,
                overspeedExcessKmhSeconds = 0.25,
                harshAccelerations = 0,
                harshBrakings = 0,
                harshCorners = 0
            )
        )
    )

    @Test
    fun roundTrip_fullDataSurvives() {
        val original = fullData()
        // Guard against accidentally testing defaults.
        assertTrue(original != DriverScoreData())
        assertTrue(original.profiles.all { it.colorArgb < 0 })

        val decoded = driverScoreFromJson(original.toJson())

        assertEquals(original, decoded)
        assertEquals(2, decoded.profiles.size)
        assertEquals("Alex", decoded.profiles[0].name)
        assertEquals(0xFF1E88E5.toInt(), decoded.profiles[0].colorArgb)
        assertEquals("Sam", decoded.profiles[1].name)
        assertEquals(0xFFE53935.toInt(), decoded.profiles[1].colorArgb)
        assertEquals("p-sam", decoded.currentProfileId)
        assertEquals(2, decoded.trips.size)
        assertEquals(12345.5, decoded.trips[0].distanceMeters, 0.0)
        assertEquals(1620.25, decoded.trips[0].movingSeconds, 0.0)
        assertEquals(45.75, decoded.trips[0].overspeedExcessKmhSeconds, 0.0)
        assertEquals(87, decoded.trips[0].score)
        assertEquals(1_700_001_800_000L, decoded.trips[0].endedAtMs)
        assertEquals("p-sam", decoded.trips[1].profileId)
        assertEquals(0.1, decoded.trips[1].movingSeconds, 0.0)
    }

    @Test
    fun roundTrip_defaultEmptyDataSurvives() {
        val empty = DriverScoreData()
        assertEquals(empty, driverScoreFromJson(empty.toJson()))
    }

    @Test
    fun roundTrip_nullCurrentProfileSurvives() {
        val data = fullData().copy(currentProfileId = null)
        val decoded = driverScoreFromJson(data.toJson())
        assertEquals(data, decoded)
        assertNull(decoded.currentProfileId)
    }

    @Test
    fun decode_nullBlankAndCorruptJson_returnsEmpty() {
        assertEquals(DriverScoreData(), driverScoreFromJson(null))
        assertEquals(DriverScoreData(), driverScoreFromJson(""))
        assertEquals(DriverScoreData(), driverScoreFromJson("   "))
        assertEquals(DriverScoreData(), driverScoreFromJson("{not valid json"))
        assertEquals(DriverScoreData(), driverScoreFromJson("hello"))
        assertEquals(DriverScoreData(), driverScoreFromJson("{\"profiles\":[\"truncated\":\""))
    }

    @Test
    fun decode_nonObjectJson_returnsEmpty() {
        assertEquals(DriverScoreData(), driverScoreFromJson("[1,2,3]"))
        assertEquals(DriverScoreData(), driverScoreFromJson("\"text\""))
        assertEquals(DriverScoreData(), driverScoreFromJson("42"))
        assertEquals(DriverScoreData(), driverScoreFromJson("true"))
        assertEquals(DriverScoreData(), driverScoreFromJson("null"))
    }

    @Test
    fun decode_unknownKeys_areIgnored() {
        val json = """{"version":1,"someFutureKey":123,"nested":{"a":1},
            "profiles":[{"id":"p-1","name":"Alex","badge":"gold"}],
            "trips":[{"id":"t-1","profileId":"p-1","score":70,"weather":"rain"}]}"""
        val decoded = driverScoreFromJson(json)
        assertEquals(1, decoded.profiles.size)
        assertEquals("Alex", decoded.profiles[0].name)
        assertEquals(DriverProfileColors.PALETTE.first(), decoded.profiles[0].colorArgb)
        assertEquals(1, decoded.trips.size)
        assertEquals(70, decoded.trips[0].score)
        assertNull(decoded.currentProfileId)
    }

    @Test
    fun decode_missingFields_useDefaults() {
        val json = """{"profiles":[{"id":"p-1","name":"Alex"}],"trips":[{"id":"t-1","profileId":"p-1"}]}"""
        val decoded = driverScoreFromJson(json)

        val profile = decoded.profiles.single()
        assertEquals("p-1", profile.id)
        assertEquals("Alex", profile.name)
        assertEquals(DriverProfileColors.PALETTE.first(), profile.colorArgb)
        assertNull(decoded.currentProfileId)

        val trip = decoded.trips.single()
        assertEquals("t-1", trip.id)
        assertEquals("p-1", trip.profileId)
        assertEquals(0L, trip.startedAtMs)
        assertEquals(0L, trip.endedAtMs)
        assertEquals(0.0, trip.distanceMeters, 0.0)
        assertEquals(0.0, trip.movingSeconds, 0.0)
        assertEquals(0, trip.score)
        assertEquals(0.0, trip.overspeedSeconds, 0.0)
        assertEquals(0.0, trip.overspeedExcessKmhSeconds, 0.0)
        assertEquals(0, trip.harshAccelerations)
        assertEquals(0, trip.harshBrakings)
        assertEquals(0, trip.harshCorners)
    }

    @Test
    fun decode_wrongTypes_doNotThrowAndGiveDefaults() {
        val json = """{
            "version":"one",
            "profiles":[{"id":"p-1","name":"Alex","color":"blue"}],
            "currentProfileId":42,
            "trips":[{
                "id":"t-1","profileId":"p-1",
                "startedAtMs":"yesterday","endedAtMs":true,
                "distanceMeters":"far","movingSeconds":{},
                "score":"high","overspeedSeconds":[],
                "overspeedExcessKmhSeconds":null,
                "harshAccelerations":"x","harshBrakings":false,"harshCorners":[]
            }]
        }"""
        val decoded = driverScoreFromJson(json)

        val profile = decoded.profiles.single()
        assertEquals("p-1", profile.id)
        assertEquals(DriverProfileColors.PALETTE.first(), profile.colorArgb)
        assertNull(decoded.currentProfileId)

        val trip = decoded.trips.single()
        assertEquals(0L, trip.startedAtMs)
        assertEquals(0L, trip.endedAtMs)
        assertEquals(0.0, trip.distanceMeters, 0.0)
        assertEquals(0.0, trip.movingSeconds, 0.0)
        assertEquals(0, trip.score)
        assertEquals(0.0, trip.overspeedSeconds, 0.0)
        assertEquals(0.0, trip.overspeedExcessKmhSeconds, 0.0)
        assertEquals(0, trip.harshAccelerations)
        assertEquals(0, trip.harshBrakings)
        assertEquals(0, trip.harshCorners)
    }

    @Test
    fun decode_currentProfileIdPointingAtMissingProfile_becomesNull() {
        val json = """{"profiles":[{"id":"p-1","name":"Alex"}],"currentProfileId":"p-ghost"}"""
        assertNull(driverScoreFromJson(json).currentProfileId)

        val noProfiles = """{"currentProfileId":"p-ghost"}"""
        assertNull(driverScoreFromJson(noProfiles).currentProfileId)

        val matching = """{"profiles":[{"id":"p-1","name":"Alex"}],"currentProfileId":"p-1"}"""
        assertEquals("p-1", driverScoreFromJson(matching).currentProfileId)
    }

    @Test
    fun decode_negativeArgbColours_surviveUnclamped() {
        val json = """{"profiles":[
            {"id":"p-1","name":"Alex","color":-14545121},
            {"id":"p-2","name":"Sam","color":-16777216}
        ]}"""
        val decoded = driverScoreFromJson(json)
        assertEquals(-14545121, decoded.profiles[0].colorArgb)
        assertEquals(-16777216, decoded.profiles[1].colorArgb)
        assertTrue(decoded.profiles.all { it.colorArgb < 0 })
    }

    @Test
    fun decode_profileEntriesMissingRequiredFields_areSkipped() {
        val json = """{"profiles":[
            {"name":"No id"},
            {"id":"p-no-name"},
            {"id":"p-blank-name","name":"   "},
            {"id":"   ","name":"Blank id"},
            "not-an-object",
            null,
            {"id":"p-1","name":"Alex","color":-14545121}
        ]}"""
        val decoded = driverScoreFromJson(json)
        assertEquals(listOf(DriverProfile("p-1", "Alex", -14545121)), decoded.profiles)
    }

    @Test
    fun decode_tripEntriesMissingRequiredFields_areSkipped() {
        val json = """{"trips":[
            {"profileId":"p-1"},
            {"id":"   ","profileId":"p-1"},
            {"id":"t-no-profile"},
            {"id":"t-blank-profile","profileId":"  "},
            {"id":12,"profileId":"p-1"},
            {"id":"t-1","profileId":12},
            "not-an-object",
            null,
            {"id":"t-ok","profileId":"p-1","score":70}
        ]}"""
        val decoded = driverScoreFromJson(json)
        assertEquals(1, decoded.trips.size)
        assertEquals("t-ok", decoded.trips.single().id)
        assertEquals(70, decoded.trips.single().score)
    }

    @Test
    fun decode_duplicateIds_keepFirstEntry() {
        val json = """{
            "profiles":[
                {"id":"p-1","name":"First","color":-1},
                {"id":"p-1","name":"Second","color":-2},
                {"id":"p-2","name":"Other","color":-3}
            ],
            "trips":[
                {"id":"t-1","profileId":"p-1","score":50},
                {"id":"t-1","profileId":"p-2","score":60},
                {"id":"t-2","profileId":"p-2","score":80}
            ]
        }"""
        val decoded = driverScoreFromJson(json)
        assertEquals(2, decoded.profiles.size)
        assertEquals("First", decoded.profiles[0].name)
        assertEquals(-1, decoded.profiles[0].colorArgb)
        assertEquals("Other", decoded.profiles[1].name)

        assertEquals(2, decoded.trips.size)
        assertEquals("t-1", decoded.trips[0].id)
        assertEquals("p-1", decoded.trips[0].profileId)
        assertEquals(50, decoded.trips[0].score)
        assertEquals("t-2", decoded.trips[1].id)
    }

    @Test
    fun decode_scoreOutOfRange_isClamped() {
        val json = """{"trips":[
            {"id":"t-high","profileId":"p-1","score":150},
            {"id":"t-low","profileId":"p-1","score":-5},
            {"id":"t-edge-high","profileId":"p-1","score":100},
            {"id":"t-edge-low","profileId":"p-1","score":0},
            {"id":"t-fraction","profileId":"p-1","score":87.9}
        ]}"""
        val trips = driverScoreFromJson(json).trips.associateBy { it.id }
        assertEquals(100, trips.getValue("t-high").score)
        assertEquals(0, trips.getValue("t-low").score)
        assertEquals(100, trips.getValue("t-edge-high").score)
        assertEquals(0, trips.getValue("t-edge-low").score)
        assertEquals(87, trips.getValue("t-fraction").score)
    }

    @Test
    fun decode_negativeCountersTimesDistances_areClampedToZero() {
        val json = """{"trips":[{
            "id":"t-1","profileId":"p-1",
            "startedAtMs":-1,"endedAtMs":-100,
            "distanceMeters":-5.5,"movingSeconds":-2,
            "score":-1,"overspeedSeconds":-3,
            "overspeedExcessKmhSeconds":-4,
            "harshAccelerations":-1,"harshBrakings":-2,"harshCorners":-3
        }]}"""
        val trip = driverScoreFromJson(json).trips.single()
        assertEquals(0L, trip.startedAtMs)
        assertEquals(0L, trip.endedAtMs)
        assertEquals(0.0, trip.distanceMeters, 0.0)
        assertEquals(0.0, trip.movingSeconds, 0.0)
        assertEquals(0, trip.score)
        assertEquals(0.0, trip.overspeedSeconds, 0.0)
        assertEquals(0.0, trip.overspeedExcessKmhSeconds, 0.0)
        assertEquals(0, trip.harshAccelerations)
        assertEquals(0, trip.harshBrakings)
        assertEquals(0, trip.harshCorners)
    }

    @Test
    fun decode_nonArrayProfilesAndTrips_areIgnored() {
        val json = """{"profiles":"oops","trips":{"id":"t-1"},"currentProfileId":"p-1"}"""
        val decoded = driverScoreFromJson(json)
        assertEquals(DriverScoreData(), decoded)
    }

    @Test
    fun encodedJson_isAVersionedObjectWithExpectedKeys() {
        val json = fullData().toJson()
        assertTrue(json.trim().startsWith("{"))
        assertTrue(json.contains("\"version\":1"))
        assertTrue(json.contains("\"profiles\""))
        assertTrue(json.contains("\"currentProfileId\":\"p-sam\""))
        assertTrue(json.contains("\"trips\""))
        assertTrue(json.contains("\"profileId\":\"p-alex\""))
        assertTrue(json.contains("\"score\":87"))
        assertTrue(json.contains("\"distanceMeters\":12345.5"))
        assertTrue(json.contains("\"harshCorners\":3"))

        val emptyJson = DriverScoreData().toJson()
        assertTrue(emptyJson.contains("\"currentProfileId\":null"))
        assertTrue(emptyJson.contains("\"profiles\":[]"))
        assertTrue(emptyJson.contains("\"trips\":[]"))
    }

    @Test
    fun codecObject_matchesTopLevelFunctions() {
        val data = fullData()
        assertEquals(data.toJson(), DriverScoreCodec.encode(data))
        assertEquals(data, DriverScoreCodec.decode(DriverScoreCodec.encode(data)))
        assertEquals(DriverScoreData(), DriverScoreCodec.decode("garbage"))
    }
}
