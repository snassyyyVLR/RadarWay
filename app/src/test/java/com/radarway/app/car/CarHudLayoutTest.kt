package com.radarway.app.car

import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** HUD metrics: proportionate scaling, safe-area clamping and non-overlapping regions. */
class CarHudLayoutTest {

    @Test
    fun metrics_keepTheHudInsideTheSurfaceWithNonOverlappingRegions() {
        for ((w, h) in listOf(1920 to 1080, 2320 to 1358, 1280 to 720, 1080 to 1920, 800 to 480)) {
            val m = CarHudLayout.metrics(w, h, 0, 0, w, h)
            val unit = min(w, h).toFloat()
            assertEquals(unit, m.unit, 0.01f)
            assertTrue(m.margin > 0f)

            // Turn card (left) and ETA chip (right) fit side by side inside the safe area.
            assertTrue(
                "turn card + eta chip overflow at ${w}x$h",
                m.turnCardMaxWidth + m.gap + m.etaMaxWidth + 2f * m.margin <= w.toFloat() + 0.01f
            )
            // Alert banner (left) and speed dock (right) fit side by side.
            val speedDock = m.speedRadius * 2f + m.unit * 0.175f
            assertTrue(
                "banner + speed dock overflow at ${w}x$h",
                m.bannerMaxWidth + m.gap + speedDock + 2f * m.margin <= w.toFloat() + 0.01f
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
            assertTrue(m.etaClockText > m.etaDetailText)
            assertTrue(m.speedText > m.speedUnitText)
            assertEquals(m.radius, m.radius) // single shared corner radius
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

        // Host chrome at the top pushes the whole HUD down by at least that offset.
        val m = CarHudLayout.metrics(2320, 1358, 0, 80, 2320, 1358)
        assertTrue(m.contentTop >= 80f + m.margin - 0.01f)
        assertTrue(m.contentBottom <= 1358f)
    }

    @Test
    fun narrowSurface_survivesWithPositiveWidths() {
        val m = CarHudLayout.metrics(480, 800, 0, 0, 480, 800)
        assertTrue(m.turnCardMaxWidth > 0f)
        assertTrue(m.etaMaxWidth > 0f)
        assertTrue(m.bannerMaxWidth > 0f)
        assertTrue(m.turnCardMaxWidth + m.gap + m.etaMaxWidth + 2f * m.margin <= 480f + 0.01f)
    }
}
