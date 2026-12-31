package com.radarway.app.car

import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HUD metrics: proportionate scaling, visible-area clamping and non-overlapping regions. */
class CarHudLayoutTest {

    @Test
    fun metrics_keepTheHudInsideTheSurfaceWithNonOverlappingRegions() {
        for ((w, h) in listOf(1920 to 1080, 2320 to 1358, 1280 to 720, 1080 to 1920, 800 to 480)) {
            val m = CarHudLayout.metrics(w, h, 0, 0, w, h)
            val unit = min(w, h).toFloat()
            assertEquals(unit, m.unit, 0.01f)
            assertTrue(m.margin > 0f)

            // The turn board (top-left) stays inside the area; the top-right corner is the
            // host's (icon-only action strip), so the ETA lives inside the board.
            assertTrue(
                "turn board overflow at ${w}x$h",
                m.turnCardMaxWidth + 2f * m.margin <= w.toFloat() + 0.01f
            )
            // Alert banner (left) and speed dock (right) fit side by side.
            assertTrue(
                "banner + speed dock overflow at ${w}x$h",
                m.bannerMaxWidth + m.gap + m.speedDockWidth + 2f * m.margin <= w.toFloat() + 0.01f
            )
            // HUD panels sit above the attribution strip, which is inside the surface.
            assertTrue(m.contentBottom > h / 2f)
            assertTrue(m.contentBottom - m.bannerHeight > h * 0.3f)
            assertTrue(m.attributionBaseline > m.contentBottom)
            assertTrue(m.attributionBaseline <= h.toFloat())
            assertTrue(m.contentLeft >= 0f && m.contentTop >= 0f)
            assertTrue(m.contentRight <= w.toFloat())

            // One consistent text hierarchy across all panel sizes.
            assertTrue(m.distanceText > m.instructionText)
            assertTrue(m.instructionText > m.thenText)
            assertTrue(m.thenLabelText < m.thenText)
            assertTrue(m.etaDurationText > m.etaDetailText)
            assertTrue(m.speedText > m.speedUnitText)
            // Signage radii hierarchy: cards > tiles > chips, one outline / shadow per frame.
            assertTrue(m.radius > m.tileRadius && m.tileRadius > m.chipRadius && m.chipRadius > 0f)
            assertTrue(m.outlinePx >= 2f && m.shadowPx >= 2f)
        }
    }

    @Test
    fun safeArea_isClampedToTheSurfaceAndAnchorsTheHud() {
        val box = CarHudLayout.safeArea(1920, 1080, -20, 10, 3000, 2000)
        assertEquals(0f, box.left, 0f)
        assertEquals(10f, box.top, 0f)
        assertEquals(1920f, box.right, 0f)
        assertEquals(1080f, box.bottom, 0f)

        val empty = CarHudLayout.safeArea(1920, 1080, 500, 500, 500, 500)
        assertTrue(empty.right > empty.left && empty.bottom > empty.top)

        // A multi-view window: the HUD anchors on the window's edges, not the surface's.
        val m = CarHudLayout.metrics(2320, 1358, 1160, 80, 2320, 759)
        assertTrue(m.contentLeft >= 1160f + m.margin - 0.01f)
        assertTrue(m.contentTop >= 80f + m.margin - 0.01f)
        assertTrue(m.contentRight <= 2320f + 0.01f)
        assertTrue(m.contentBottom <= 759f + 0.01f)
    }

    @Test
    fun turnBoardRows_neverOverlapAndFollowTheSignageOrder() {
        for ((w, h) in listOf(1920 to 1080, 2320 to 1358, 720 to 400, 400 to 720)) {
            val m = CarHudLayout.metrics(w, h, 0, 0, w, h)
            for (lines in 1..2) {
                for (offRoute in listOf(false, true)) {
                    val rows = CarTurnBoardLayout.rows(
                        offRoute = offRoute,
                        instructionLines = lines,
                        hasThen = true,
                        hasEta = true,
                        m = m
                    )
                    assertTrue(rows.distanceHeight > 0f)
                    assertEquals(rows.distanceHeight, rows.instructionTop, 0.001f)
                    val instrBottom = rows.instructionTop + lines * rows.instructionLineHeight
                    assertTrue("then row overlaps instructions", rows.thenTop > instrBottom)
                    assertTrue("then row has no height", rows.thenHeight > 0f)
                    val thenBottom = rows.thenTop + rows.thenHeight
                    assertTrue("ETA row overlaps the then row", rows.etaTop > thenBottom)
                    assertTrue("ETA row has no height", rows.etaHeight > 0f)
                    assertEquals(rows.etaTop + rows.etaHeight, rows.totalHeight, 0.001f)
                }
            }
            // Without a then/ETA row the rows collapse cleanly.
            val bare = CarTurnBoardLayout.rows(false, 1, hasThen = false, hasEta = false, m = m)
            assertEquals(bare.distanceHeight + bare.instructionLineHeight, bare.totalHeight, 0.001f)
        }
    }

    @Test
    fun narrowSurface_survivesWithPositiveWidths() {
        val m = CarHudLayout.metrics(480, 800, 0, 0, 480, 800)
        assertTrue(m.turnCardMaxWidth > 0f)
        assertTrue(m.bannerMaxWidth > 0f)
        assertTrue(m.turnCardMaxWidth + 2f * m.margin <= 480f + 0.01f)
    }
}
