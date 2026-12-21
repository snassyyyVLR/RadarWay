package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [LaneGuidance], [LaneGuidanceParser] and lane propagation in [ValhallaRouter]. */
class LaneGuidanceTest {

    /** Real-shaped Valhalla `intersections`: active/valid lanes, a multi-direction lane and a sign. */
    private val maneuverFixture: String = """
        {
          "type": 20,
          "instruction": "Take the exit.",
          "intersections": [
            {
              "sign": {
                "exit_number": ["12"],
                "exit_toward": ["Paris"],
                "exit_branch_east": ["A6"]
              },
              "lanes": [
                {"valid": true, "active": false, "directions": ["left"]},
                {"valid": true, "active": true, "directions": ["straight", "right"], "length": 120},
                {"valid": false, "active": false, "directions": ["slight left"]}
              ]
            },
            {
              "lanes": [
                {"valid": true, "active": true, "directions": ["right"]}
              ]
            }
          ]
        }
    """.trimIndent()

    // ---------------------------------------------------------------------------------------
    // forManeuver / displayLanes
    // ---------------------------------------------------------------------------------------

    @Test
    fun forManeuver_usesFirstIntersectionWithLanesAndSign() {
        val guidance = LaneGuidanceParser.forManeuver(JSONObject(maneuverFixture))

        assertFalse(guidance.isEmpty)
        assertEquals(3, guidance.lanes.size)
        assertEquals(listOf(LaneDirection.LEFT), guidance.lanes[0].directions)
        assertTrue(guidance.lanes[0].valid)
        assertFalse(guidance.lanes[0].active)
        assertFalse(guidance.lanes[0].isStraight)

        assertEquals(listOf(LaneDirection.STRAIGHT, LaneDirection.RIGHT), guidance.lanes[1].directions)
        assertTrue(guidance.lanes[1].isStraight)
        assertTrue(guidance.lanes[1].valid)
        assertTrue(guidance.lanes[1].active)

        assertFalse(guidance.lanes[2].valid)
        assertEquals(listOf(LaneDirection.SLIGHT_LEFT), guidance.lanes[2].directions)

        // The second intersection must be ignored: only the first intersection describes this manoeuvre.
        assertEquals("12", guidance.exitNumber)
        assertEquals(listOf("Paris"), guidance.toward)
        assertEquals(listOf("A6"), guidance.signNames)

        // Invalid lanes are dropped from the drawing.
        assertEquals(2, guidance.displayLanes.size)
        assertEquals(listOf(false, true), guidance.displayLanes.map { it.active })
    }

    @Test
    fun displayLanes_whenNoLaneIsValid_keepsAllLanes() {
        val lanes = listOf(
            LaneInfo(listOf(LaneDirection.STRAIGHT), valid = false, active = false),
            LaneInfo(listOf(LaneDirection.RIGHT), valid = false, active = true)
        )
        val guidance = LaneGuidance(lanes = lanes)

        assertEquals(lanes, guidance.displayLanes)
        assertFalse(guidance.isEmpty)
    }

    @Test
    fun displayLanes_emptyLanes_isEmpty() {
        val guidance = LaneGuidance()
        assertTrue(guidance.isEmpty)
        assertTrue(guidance.displayLanes.isEmpty())
    }

    @Test
    fun sign_towardFallsBackToExitBranch_whenNoExitToward() {
        val maneuver = JSONObject(
            """
            {"intersections": [{
              "sign": {"exit_number": ["7"], "exit_branch_north": ["Lyon"], "exit_branch_south": ["Marseille"]},
              "lanes": [{"valid": true, "active": true, "directions": ["straight"]}]
            }]}
            """.trimIndent()
        )

        val guidance = LaneGuidanceParser.forManeuver(maneuver)

        assertEquals("7", guidance.exitNumber)
        assertEquals(listOf("Lyon", "Marseille"), guidance.toward)
        assertEquals(listOf("Lyon", "Marseille"), guidance.signNames)
        assertEquals("Sortie 7 · Lyon, Marseille", LaneGuidanceParser.signText(guidance))
    }

    // ---------------------------------------------------------------------------------------
    // parseDirection
    // ---------------------------------------------------------------------------------------

    @Test
    fun parseDirection_handlesValhallaSpellingsCaseInsensitively() {
        assertEquals(LaneDirection.LEFT, LaneGuidanceParser.parseDirection("left"))
        assertEquals(LaneDirection.LEFT, LaneGuidanceParser.parseDirection("LEFT"))
        assertEquals(LaneDirection.RIGHT, LaneGuidanceParser.parseDirection("Right"))
        assertEquals(LaneDirection.STRAIGHT, LaneGuidanceParser.parseDirection("straight"))
        assertEquals(LaneDirection.SLIGHT_LEFT, LaneGuidanceParser.parseDirection("slight left"))
        assertEquals(LaneDirection.SLIGHT_LEFT, LaneGuidanceParser.parseDirection("slight_left"))
        assertEquals(LaneDirection.SLIGHT_RIGHT, LaneGuidanceParser.parseDirection("slight right"))
        assertEquals(LaneDirection.SLIGHT_RIGHT, LaneGuidanceParser.parseDirection("Slight_Right"))
        assertEquals(LaneDirection.SHARP_LEFT, LaneGuidanceParser.parseDirection("sharp left"))
        assertEquals(LaneDirection.SHARP_LEFT, LaneGuidanceParser.parseDirection("sharp_left"))
        assertEquals(LaneDirection.SHARP_RIGHT, LaneGuidanceParser.parseDirection("sharp right"))
        assertEquals(LaneDirection.U_TURN, LaneGuidanceParser.parseDirection("uturn"))
        assertEquals(LaneDirection.U_TURN, LaneGuidanceParser.parseDirection("u-turn"))
        assertEquals(LaneDirection.REVERSE, LaneGuidanceParser.parseDirection("reverse"))
        assertEquals(LaneDirection.MERGE, LaneGuidanceParser.parseDirection("merge"))
    }

    @Test
    fun parseDirection_unknownAndGarbage() {
        assertEquals(LaneDirection.UNKNOWN, LaneGuidanceParser.parseDirection("roundabout"))
        assertEquals(LaneDirection.UNKNOWN, LaneGuidanceParser.parseDirection(""))
        assertEquals(LaneDirection.UNKNOWN, LaneGuidanceParser.parseDirection("  ???  "))
        assertEquals(LaneDirection.UNKNOWN, LaneGuidanceParser.parseDirection("north-east"))
    }

    // ---------------------------------------------------------------------------------------
    // signText
    // ---------------------------------------------------------------------------------------

    @Test
    fun signText_formatsFrenchAndEnglish() {
        val full = LaneGuidance(exitNumber = "12", toward = listOf("Paris"))
        assertEquals("Sortie 12 · Paris", LaneGuidanceParser.signText(full))
        assertEquals("Sortie 12 · Paris", LaneGuidanceParser.signText(full, "fr-FR"))
        assertEquals("Exit 12 · Paris", LaneGuidanceParser.signText(full, "en-US"))

        val towardOnly = LaneGuidance(toward = listOf("Paris"))
        assertEquals("Vers Paris", LaneGuidanceParser.signText(towardOnly, "fr-FR"))
        assertEquals("Toward Paris", LaneGuidanceParser.signText(towardOnly, "en-GB"))

        val exitOnly = LaneGuidance(exitNumber = "12")
        assertEquals("Sortie 12", LaneGuidanceParser.signText(exitOnly))
        assertEquals("Exit 12", LaneGuidanceParser.signText(exitOnly, "en-US"))

        val signNamesOnly = LaneGuidance(exitNumber = "12", signNames = listOf("A6"))
        assertEquals("Sortie 12 · A6", LaneGuidanceParser.signText(signNamesOnly))

        assertNull(LaneGuidanceParser.signText(LaneGuidance()))
        assertNull(LaneGuidanceParser.signText(LaneGuidance(exitNumber = " ", toward = listOf(" "))))
    }

    // ---------------------------------------------------------------------------------------
    // Empty / garbage JSON
    // ---------------------------------------------------------------------------------------

    @Test
    fun forManeuver_emptyAndGarbageJson_returnsEmptyGuidance() {
        val inputs = listOf(
            "{}",
            """{"intersections": []}""",
            """{"intersections": "oops"}""",
            """{"intersections": 42}""",
            """{"intersections": [42, null, "x"]}""",
            """{"intersections": [{"lanes": "bad"}]}""",
            """{"intersections": [{"lanes": [42, "x"], "sign": "nope"}]}"""
        )
        for (input in inputs) {
            val guidance = LaneGuidanceParser.forManeuver(JSONObject(input))
            assertTrue("expected empty guidance for $input, got $guidance", guidance.isEmpty)
            assertTrue(guidance.displayLanes.isEmpty())
            assertNull(LaneGuidanceParser.signText(guidance))
        }
    }

    @Test
    fun forManeuver_laneWithoutValidFlag_isNotValid() {
        val maneuver = JSONObject(
            """{"intersections": [{"lanes": [{"directions": ["straight"]}]}]}"""
        )

        val guidance = LaneGuidanceParser.forManeuver(maneuver)

        assertEquals(1, guidance.lanes.size)
        assertFalse(guidance.lanes[0].valid)
        assertFalse(guidance.lanes[0].active)
        // None valid -> displayLanes keeps all lanes.
        assertEquals(guidance.lanes, guidance.displayLanes)
        assertNull(guidance.exitNumber)
        assertTrue(guidance.toward.isEmpty())
    }

    // ---------------------------------------------------------------------------------------
    // ValhallaRouter.parseRouteResponse propagation
    // ---------------------------------------------------------------------------------------

    @Test
    fun parseRouteResponse_carriesLaneGuidanceIntoStep() {
        val points = listOf(
            LatLon(48.8566, 2.3522),
            LatLon(48.86, 2.34),
            LatLon(48.87, 2.33)
        )
        val fixture = """
            {
              "trip": {
                "status": 0,
                "summary": {"length": 1.2, "time": 120.0},
                "legs": [
                  {
                    "shape": ${jsonString(encodePolyline(points))},
                    "summary": {"length": 1.2, "time": 120.0},
                    "maneuvers": [
                      {
                        "type": 10,
                        "instruction": "Turn right.",
                        "length": 1.2,
                        "time": 120.0,
                        "begin_shape_index": 0,
                        "street_names": ["D1"],
                        "intersections": [
                          {
                            "lanes": [
                              {"valid": true, "active": true, "directions": ["straight", "right"], "length": 100},
                              {"valid": false, "active": false, "directions": ["left"]}
                            ],
                            "sign": {"exit_number": ["12"], "exit_toward": ["Paris"]}
                          }
                        ]
                      },
                      {
                        "type": 4,
                        "instruction": "Arrive.",
                        "length": 0.0,
                        "time": 0.0,
                        "begin_shape_index": 2
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val candidates = ValhallaRouter.parseRouteResponse(fixture)

        assertEquals(1, candidates.size)
        val steps = candidates[0].steps
        assertEquals(2, steps.size)

        val guidance = steps[0].laneGuidance
        assertFalse(guidance.isEmpty)
        assertEquals(2, guidance.lanes.size)
        assertEquals(listOf(LaneDirection.STRAIGHT, LaneDirection.RIGHT), guidance.lanes[0].directions)
        assertTrue(guidance.lanes[0].valid)
        assertTrue(guidance.lanes[0].active)
        assertFalse(guidance.lanes[1].valid)
        assertEquals("12", guidance.exitNumber)
        assertEquals(listOf("Paris"), guidance.toward)
        assertEquals(1, guidance.displayLanes.size)
        assertEquals("Sortie 12 · Paris", LaneGuidanceParser.signText(guidance))

        // A manoeuvre without intersections keeps the default empty guidance.
        assertTrue(steps[1].laneGuidance.isEmpty)
    }

    @Test
    fun routeStep_defaultLaneGuidanceIsEmpty() {
        val step = RouteStep(
            instruction = "Continue.",
            name = "D1",
            distanceMeters = 100.0,
            durationSeconds = 10.0,
            beginIndex = 0
        )
        assertTrue(step.laneGuidance.isEmpty)
        val withGuidance = step.copy(laneGuidance = LaneGuidance(exitNumber = "3"))
        assertEquals("3", withGuidance.laneGuidance.exitNumber)
        assertEquals(step.instruction, withGuidance.instruction)
    }

    // ---------------------------------------------------------------------------------------
    // Helpers: independent polyline encoder for the fixture
    // ---------------------------------------------------------------------------------------

    /** Reference polyline-6 encoder for the fixtures (Google algorithm). */
    private fun encodePolyline(points: List<LatLon>): String {
        val out = StringBuilder()
        var prevLat = 0L
        var prevLon = 0L
        for (point in points) {
            val lat = Math.round(point.lat * 1_000_000.0)
            val lon = Math.round(point.lon * 1_000_000.0)
            appendValue(out, lat - prevLat)
            appendValue(out, lon - prevLon)
            prevLat = lat
            prevLon = lon
        }
        return out.toString()
    }

    private fun appendValue(out: StringBuilder, delta: Long) {
        var value = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (value >= 0x20) {
            out.append((((value and 0x1f) or 0x20) + 63).toInt().toChar())
            value = value shr 5
        }
        out.append((value + 63).toInt().toChar())
    }

    /** Escapes the two characters that encoded polylines can contain and JSON cannot carry raw. */
    private fun jsonString(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(ch)
            }
        }
        append('"')
    }
}
