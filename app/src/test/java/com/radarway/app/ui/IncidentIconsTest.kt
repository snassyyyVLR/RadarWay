package com.radarway.app.ui

import com.radarway.app.core.AlertType
import com.radarway.app.core.ProximityLevel
import com.radarway.app.map.MarkerImages
import com.radarway.app.map.allAlertIconIds
import com.radarway.app.map.typeIconId
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Consistency tests for the generated icon tables (Lucide incident icons, Lucide UI glyphs,
 * Material Symbols manoeuvre icons) and the map-marker id space they feed.
 */
class IncidentIconsTest {

    private val designDir: File? = listOf(
        File("../design/incident-icons"),
        File("design/incident-icons")
    ).firstOrNull { it.isDirectory }

    @Test
    fun everyAlertTypeHasAnIcon() {
        assertEquals(AlertType.entries.toSet(), IncidentIconPaths.BY_TYPE.keys)
        for (type in AlertType.entries) {
            val paths = IncidentIconPaths.BY_TYPE.getValue(type)
            assertTrue("${type.name} must have at least one path", paths.isNotEmpty())
            for (p in paths) {
                assertTrue("${type.name} has an empty path", p.data.isNotBlank())
                val head = p.data.trimStart().firstOrNull()
                assertTrue(
                    "${type.name} path must start with M/m: ${p.data.take(12)}",
                    head == 'M' || head == 'm'
                )
            }
            // Incident icons are Lucide stroke icons (no filled Material-style paths mixed in).
            assertTrue("${type.name} must not contain filled paths", paths.none { it.filled })
        }
    }

    @Test
    fun everyAlertTypeHasASlugAndSvgFile() {
        assertEquals(AlertType.entries.toSet(), IncidentIconPaths.SLUGS.keys)
        val slugs = IncidentIconPaths.SLUGS.values
        assertEquals("slugs must be unique", slugs.size, slugs.toSet().size)
        val dir = designDir
        if (dir != null) {
            for (type in AlertType.entries) {
                val file = File(dir, "${IncidentIconPaths.SLUGS.getValue(type)}.svg")
                assertTrue("missing SVG ${file.path}", file.isFile)
                assertTrue("SVG ${file.name} must contain a path", file.readText().contains("<path"))
            }
        }
    }

    @Test
    fun uiGlyphsCoverTheHudButtons() {
        for (name in listOf("NAVIGATE", "SETTINGS", "RECENTER", "REPORT", "BELL", "GAUGE", "ROUTE", "MAP", "SIREN", "INFO", "SLIDERS", "CHEVRON")) {
            val paths = AppGlyphPaths.BY_NAME[name]
            assertNotNull("missing UI glyph $name", paths)
            assertTrue("UI glyph $name is empty", paths!!.isNotEmpty())
        }
    }

    @Test
    fun maneuverIconsCoverEveryValhallaTypeTheAppUses() {
        val expected = listOf(
            ManeuverType.NONE, ManeuverType.START, ManeuverType.START_RIGHT, ManeuverType.START_LEFT,
            ManeuverType.DESTINATION, ManeuverType.BECOMES, ManeuverType.CONTINUE,
            ManeuverType.SLIGHT_RIGHT, ManeuverType.RIGHT, ManeuverType.SHARP_RIGHT,
            ManeuverType.U_TURN_RIGHT, ManeuverType.U_TURN_LEFT, ManeuverType.SHARP_LEFT,
            ManeuverType.LEFT, ManeuverType.SLIGHT_LEFT, ManeuverType.RAMP_STRAIGHT,
            ManeuverType.RAMP_RIGHT, ManeuverType.RAMP_LEFT, ManeuverType.EXIT_RIGHT,
            ManeuverType.EXIT_LEFT, ManeuverType.STAY_STRAIGHT, ManeuverType.STAY_RIGHT,
            ManeuverType.STAY_LEFT, ManeuverType.MERGE, ManeuverType.ROUNDABOUT_ENTER,
            ManeuverType.ROUNDABOUT_EXIT, ManeuverType.MERGE_RIGHT, ManeuverType.MERGE_LEFT
        )
        for (type in expected) {
            val paths = ManeuverIconPaths.BY_TYPE[type]
            assertNotNull("missing manoeuvre glyph for type $type", paths)
            assertTrue("manoeuvre $type is empty", paths!!.isNotEmpty())
            assertTrue("manoeuvre $type should be a filled Material Symbols path", paths.all { it.filled })
        }
    }

    @Test
    fun mapMarkerIdsCoverEveryTypeAndLevel() {
        // base + 4 proximity levels + the hidden (grey duplicate) variant
        assertEquals(AlertType.entries.size * 6, MarkerImages.TYPE_IDS.size)
        assertTrue(MarkerImages.TYPE_IDS.all { it.startsWith(MarkerImages.TYPE_PREFIX) })
        for (type in AlertType.entries) {
            assertTrue(MarkerImages.TYPE_IDS.contains(typeIconId(type, null)))
            assertTrue(MarkerImages.TYPE_IDS.contains(typeIconId(type, null, hidden = true)))
            for (level in ProximityLevel.entries) {
                val id = typeIconId(type, level)
                assertTrue("$id missing from TYPE_IDS", MarkerImages.TYPE_IDS.contains(id))
                assertTrue("$id missing from ALL_IDS", MarkerImages.ALL_IDS.contains(id))
            }
        }
    }

    @Test
    fun everyAlertIconIdUsedByTheFeatureBuilderIsRegistered() {
        for (id in allAlertIconIds()) {
            assertTrue("icon id $id is not registered in MarkerImages.ALL_IDS", MarkerImages.ALL_IDS.contains(id))
        }
    }
}
