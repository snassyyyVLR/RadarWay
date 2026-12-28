package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceGuidanceTest {

    private val turnLeft = "Turn left onto Rue des Ramoneds."
    private val turnRight = "Turn right onto D 976."

    /** Valhalla DirectionsType values used below. */
    private val left = 15
    private val right = 10

    // ----------------------------------------------------------------------------------------
    // Tier sequencing
    // ----------------------------------------------------------------------------------------

    @Test
    fun farThenNearThenNow_eachSpokenOnceAsDistanceShrinks() {
        val v = VoiceAnnouncer()
        // Above every threshold: nothing.
        assertTrue(v.onProgress(0, 600.0, turnLeft, left).isEmpty())

        val far = v.onProgress(0, 449.6, turnLeft, left)
        assertEquals(1, far.size)
        assertEquals("0:far", far[0].key)
        assertEquals("Dans 450 mètres, $turnLeft", far[0].text)

        // Between far and near: nothing.
        assertTrue(v.onProgress(0, 300.0, turnLeft, left).isEmpty())
        assertTrue(v.onProgress(0, 160.0, turnLeft, left).isEmpty())

        val near = v.onProgress(0, 140.0, turnLeft, left)
        assertEquals(1, near.size)
        assertEquals("0:near", near[0].key)
        assertEquals("Dans 140 mètres, $turnLeft", near[0].text)

        // Between near and now: nothing.
        assertTrue(v.onProgress(0, 60.0, turnLeft, left).isEmpty())

        val now = v.onProgress(0, 38.0, turnLeft, left)
        assertEquals(1, now.size)
        assertEquals("0:now", now[0].key)
        assertEquals(turnLeft, now[0].text)

        // Everything has been said for this step.
        assertTrue(v.onProgress(0, 0.0, turnLeft, left).isEmpty())
    }

    @Test
    fun exactThresholdValues_triggerTheirTier() {
        val v = VoiceAnnouncer()
        assertEquals("0:far", v.onProgress(0, 450.0, turnLeft, left).single().key)
        assertEquals("0:near", v.onProgress(0, 150.0, turnLeft, left).single().key)
        assertEquals("0:now", v.onProgress(0, 40.0, turnLeft, left).single().key)
    }

    @Test
    fun repeatedTicksAtTheSameDistance_speakOnlyOnce() {
        val v = VoiceAnnouncer()
        assertEquals("0:far", v.onProgress(0, 400.0, turnLeft, left).single().key)
        repeat(10) { assertTrue(v.onProgress(0, 400.0, turnLeft, left).isEmpty()) }

        assertEquals("0:near", v.onProgress(0, 150.0, turnLeft, left).single().key)
        repeat(10) { assertTrue(v.onProgress(0, 150.0, turnLeft, left).isEmpty()) }

        assertEquals("0:now", v.onProgress(0, 40.0, turnLeft, left).single().key)
        repeat(10) { assertTrue(v.onProgress(0, 40.0, turnLeft, left).isEmpty()) }
    }

    @Test
    fun firstTickAt120m_skipsFarAndSpeaksOnlyNear() {
        val v = VoiceAnnouncer()
        val cues = v.onProgress(0, 120.0, turnLeft, left)
        assertEquals(1, cues.size)
        assertEquals("0:near", cues[0].key)
        assertEquals("Dans 120 mètres, $turnLeft", cues[0].text)

        // The skipped far tier is never spoken afterwards.
        assertTrue(v.onProgress(0, 110.0, turnLeft, left).isEmpty())

        val now = v.onProgress(0, 35.0, turnLeft, left)
        assertEquals("0:now", now.single().key)
    }

    @Test
    fun firstTickInsideNow_skipsFarAndNear() {
        val v = VoiceAnnouncer()
        val cues = v.onProgress(0, 25.0, turnLeft, left)
        assertEquals(listOf("0:now"), cues.map { it.key })
        assertEquals(turnLeft, cues.single().text)
    }

    @Test
    fun jumpFromFarToNow_coalescesToTheNowCueOnly() {
        val v = VoiceAnnouncer()
        assertEquals("0:far", v.onProgress(0, 400.0, turnLeft, left).single().key)
        // A GPS jump from 400 m to 30 m crosses near and now at once: only the urgent one is said.
        val cues = v.onProgress(0, 30.0, turnLeft, left)
        assertEquals(listOf("0:now"), cues.map { it.key })
        assertTrue(v.onProgress(0, 20.0, turnLeft, left).isEmpty())
    }

    // ----------------------------------------------------------------------------------------
    // State transitions / de-duplication keys
    // ----------------------------------------------------------------------------------------

    @Test
    fun stepIndexChange_rearmsTheTiers() {
        val v = VoiceAnnouncer()
        assertEquals("0:far", v.onProgress(0, 400.0, turnLeft, left).single().key)

        val next = v.onProgress(1, 400.0, turnRight, right)
        assertEquals(1, next.size)
        assertEquals("1:far", next[0].key)
        assertEquals("Dans 400 mètres, $turnRight", next[0].text)
    }

    @Test
    fun goingBackToAnEarlierStepIndex_rearms() {
        val v = VoiceAnnouncer()
        assertEquals("2:far", v.onProgress(2, 400.0, turnLeft, left).single().key)
        // Reroute sends the driver back to step 1 …
        assertTrue(v.onProgress(1, 500.0, turnRight, right).isEmpty())
        // … then forward to step 2 again: the far tier is armed again.
        val again = v.onProgress(2, 400.0, turnLeft, left)
        assertEquals("2:far", again.single().key)
        assertEquals("Dans 400 mètres, $turnLeft", again.single().text)
    }

    @Test
    fun reset_rearmsTheSameStep() {
        val v = VoiceAnnouncer()
        v.onProgress(0, 400.0, turnLeft, left)
        v.onProgress(0, 140.0, turnLeft, left)
        v.onProgress(0, 30.0, turnLeft, left)
        assertTrue(v.onProgress(0, 25.0, turnLeft, left).isEmpty())

        v.reset()
        val cues = v.onProgress(0, 400.0, turnLeft, left)
        assertEquals("0:far", cues.single().key)
    }

    // ----------------------------------------------------------------------------------------
    // Arrival
    // ----------------------------------------------------------------------------------------

    @Test
    fun arrivalCue_isSpokenOncePerStep() {
        val v = VoiceAnnouncer()
        v.onProgress(4, 300.0, turnLeft, left)

        val arrived = v.onProgress(4, 20.0, turnLeft, left, arrived = true)
        assertEquals(VoiceCue("arrived:4", "Vous êtes arrivé à destination."), arrived.single())

        assertTrue(v.onProgress(4, 10.0, turnLeft, left, arrived = true).isEmpty())
        // No manoeuvre cue may follow the arrival sentence for this step.
        assertTrue(v.onProgress(4, 10.0, turnLeft, left).isEmpty())
    }

    @Test
    fun arrivalCue_doesNotNeedAnInstruction() {
        val v = VoiceAnnouncer()
        val cues = v.onProgress(3, Double.NaN, "", 0, arrived = true)
        assertEquals("arrived:3", cues.single().key)
        assertEquals("Vous êtes arrivé à destination.", cues.single().text)
    }

    // ----------------------------------------------------------------------------------------
    // Filtered / nonsense input
    // ----------------------------------------------------------------------------------------

    @Test
    fun startManeuverTypes_1to3_produceNothing() {
        for (type in listOf(1, 2, 3)) {
            val v = VoiceAnnouncer()
            assertTrue(v.onProgress(0, 400.0, "Drive northwest on Rue Henri Faure.", type).isEmpty())
            assertTrue(v.onProgress(0, 140.0, "Drive northwest on Rue Henri Faure.", type).isEmpty())
            assertTrue(v.onProgress(0, 30.0, "Drive northwest on Rue Henri Faure.", type).isEmpty())
        }
    }

    @Test
    fun realManeuverTypes_areSpoken() {
        val v = VoiceAnnouncer()
        assertEquals("0:far", v.onProgress(0, 400.0, turnLeft, left).single().key)

        val v2 = VoiceAnnouncer()
        assertEquals("0:far", v2.onProgress(0, 400.0, "Continue on D 976.", 8).single().key)
    }

    @Test
    fun nonFiniteDistance_producesNothing_andDoesNotConsumeTiers() {
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(0, Double.NaN, turnLeft, left).isEmpty())
        assertTrue(v.onProgress(0, Double.POSITIVE_INFINITY, turnLeft, left).isEmpty())
        assertTrue(v.onProgress(0, Double.NEGATIVE_INFINITY, turnLeft, left).isEmpty())

        val cues = v.onProgress(0, 400.0, turnLeft, left)
        assertEquals("0:far", cues.single().key)
    }

    @Test
    fun blankInstruction_producesNothing_andDoesNotConsumeTiers() {
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(0, 400.0, "   ", left).isEmpty())
        assertTrue(v.onProgress(0, 140.0, "", left).isEmpty())

        // First valid tick is already at 130 m: the far tier is skipped, not replayed late.
        val cues = v.onProgress(0, 130.0, turnLeft, left)
        assertEquals("0:near", cues.single().key)
    }

    @Test
    fun instructionIsTrimmedButNotRewritten() {
        val v = VoiceAnnouncer()
        val cues = v.onProgress(0, 147.0, "  Turn right onto D 976.  ", right)
        assertEquals("Dans 150 mètres, Turn right onto D 976.", cues.single().text)
    }

    @Test
    fun customThresholds_areRespected() {
        val v = VoiceAnnouncer(farMeters = 200.0, nearMeters = 80.0, nowMeters = 20.0)
        assertTrue(v.onProgress(0, 250.0, turnLeft, left).isEmpty())
        assertEquals("0:far", v.onProgress(0, 190.0, turnLeft, left).single().key)
        assertEquals("0:near", v.onProgress(0, 75.0, turnLeft, left).single().key)
        assertEquals("0:now", v.onProgress(0, 15.0, turnLeft, left).single().key)
    }

    // ----------------------------------------------------------------------------------------
    // Less chatty mode
    // ----------------------------------------------------------------------------------------

    @Test
    fun lessChatty_skipsFar_speaksNearAndNowEachOnce() {
        val v = VoiceAnnouncer()
        // Way out: nothing (normal mode would have said "far" at 450 m).
        assertTrue(v.onProgress(0, 600.0, turnLeft, left, lessChatty = true).isEmpty())
        assertTrue(v.onProgress(0, 450.0, turnLeft, left, lessChatty = true).isEmpty())
        assertTrue(v.onProgress(0, 400.0, turnLeft, left, lessChatty = true).isEmpty())
        assertTrue(v.onProgress(0, 160.0, turnLeft, left, lessChatty = true).isEmpty())

        val near = v.onProgress(0, 140.0, turnLeft, left, lessChatty = true)
        assertEquals(1, near.size)
        assertEquals("0:near", near[0].key)
        assertEquals("Dans 140 mètres, $turnLeft", near[0].text)

        // Between near and now: nothing.
        assertTrue(v.onProgress(0, 60.0, turnLeft, left, lessChatty = true).isEmpty())

        val now = v.onProgress(0, 38.0, turnLeft, left, lessChatty = true)
        assertEquals(1, now.size)
        assertEquals("0:now", now[0].key)
        assertEquals(turnLeft, now[0].text)

        // Everything has been said for this step.
        assertTrue(v.onProgress(0, 5.0, turnLeft, left, lessChatty = true).isEmpty())
    }

    @Test
    fun lessChatty_exactThresholds_farIgnored_nearAndNowTrigger() {
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(0, 450.0, turnLeft, left, lessChatty = true).isEmpty())
        assertEquals("0:near", v.onProgress(0, 150.0, turnLeft, left, lessChatty = true).single().key)
        assertEquals("0:now", v.onProgress(0, 40.0, turnLeft, left, lessChatty = true).single().key)
    }

    @Test
    fun lessChatty_repeatedTicks_speakOnlyOnce() {
        val v = VoiceAnnouncer()
        repeat(10) { assertTrue(v.onProgress(0, 400.0, turnLeft, left, lessChatty = true).isEmpty()) }
        assertEquals("0:near", v.onProgress(0, 150.0, turnLeft, left, lessChatty = true).single().key)
        repeat(10) { assertTrue(v.onProgress(0, 150.0, turnLeft, left, lessChatty = true).isEmpty()) }
        assertEquals("0:now", v.onProgress(0, 40.0, turnLeft, left, lessChatty = true).single().key)
        repeat(10) { assertTrue(v.onProgress(0, 40.0, turnLeft, left, lessChatty = true).isEmpty()) }
    }

    @Test
    fun lessChatty_firstTickInsideNow_skipsNearAndSpeaksNow() {
        val v = VoiceAnnouncer()
        val cues = v.onProgress(0, 25.0, turnLeft, left, lessChatty = true)
        assertEquals(listOf("0:now"), cues.map { it.key })
        assertEquals(turnLeft, cues.single().text)
    }

    @Test
    fun lessChatty_stepChange_rearmsNearAndNow() {
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(0, 400.0, turnLeft, left, lessChatty = true).isEmpty())
        assertEquals("0:near", v.onProgress(0, 140.0, turnLeft, left, lessChatty = true).single().key)

        // Next step: far stays silent, near and now are announced for the new step.
        val next = 1
        assertTrue(v.onProgress(next, 400.0, turnRight, right, lessChatty = true).isEmpty())
        assertEquals("1:near", v.onProgress(next, 130.0, turnRight, right, lessChatty = true).single().key)
        assertEquals("1:now", v.onProgress(next, 30.0, turnRight, right, lessChatty = true).single().key)
        assertTrue(v.onProgress(next, 10.0, turnRight, right, lessChatty = true).isEmpty())

        // A step entered already inside the now threshold still speaks its now cue.
        assertEquals("2:now", v.onProgress(2, 20.0, turnLeft, left, lessChatty = true).single().key)
    }

    @Test
    fun lessChatty_keepsArrivalCue_once() {
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(4, 400.0, turnLeft, left, lessChatty = true).isEmpty())

        val arrived = v.onProgress(4, 20.0, turnLeft, left, arrived = true, lessChatty = true)
        assertEquals(VoiceCue("arrived:4", "Vous êtes arrivé à destination."), arrived.single())

        assertTrue(v.onProgress(4, 10.0, turnLeft, left, arrived = true, lessChatty = true).isEmpty())
        // No manoeuvre cue may follow the arrival sentence, in either mode.
        assertTrue(v.onProgress(4, 10.0, turnLeft, left, lessChatty = true).isEmpty())
        assertTrue(v.onProgress(4, 10.0, turnLeft, left).isEmpty())
    }

    @Test
    fun lessChatty_customThresholds_areRespected() {
        val v = VoiceAnnouncer(farMeters = 200.0, nearMeters = 80.0, nowMeters = 20.0)
        assertTrue(v.onProgress(0, 190.0, turnLeft, left, lessChatty = true).isEmpty())
        assertEquals("0:near", v.onProgress(0, 75.0, turnLeft, left, lessChatty = true).single().key)
        assertEquals("0:now", v.onProgress(0, 15.0, turnLeft, left, lessChatty = true).single().key)
    }

    @Test
    fun lessChatty_skippedFar_doesNotConsumeFarForNormalMode() {
        // Skipping the far cue in less-chatty mode leaves the far tier armed if the mode is
        // switched back to normal mid-step; normal mode then speaks it once, as before.
        val v = VoiceAnnouncer()
        assertTrue(v.onProgress(0, 400.0, turnLeft, left, lessChatty = true).isEmpty())

        val far = v.onProgress(0, 400.0, turnLeft, left, lessChatty = false)
        assertEquals("0:far", far.single().key)
        assertEquals("Dans 400 mètres, $turnLeft", far.single().text)
        assertTrue(v.onProgress(0, 400.0, turnLeft, left, lessChatty = false).isEmpty())

        // And the near/now tiers are still announced afterwards in either mode.
        assertEquals("0:near", v.onProgress(0, 140.0, turnLeft, left, lessChatty = true).single().key)
        assertEquals("0:now", v.onProgress(0, 30.0, turnLeft, left, lessChatty = true).single().key)
    }

    @Test
    fun normalModeDefault_isUnchangedByLessChattyParameter() {
        // Omitting the new parameter behaves exactly like lessChatty = false.
        val a = VoiceAnnouncer()
        val b = VoiceAnnouncer()
        val seqA = listOf(400.0, 140.0, 30.0).map { a.onProgress(0, it, turnLeft, left) }
        val seqB = listOf(400.0, 140.0, 30.0).map { b.onProgress(0, it, turnLeft, left, lessChatty = false) }
        assertEquals(seqA, seqB)
        assertEquals(listOf("0:far", "0:near", "0:now"), seqA.flatMap { cues -> cues.map { it.key } })
    }

    @Test
    fun lessChatty_filtersStartManeuversAndBadInputLikeNormalMode() {
        val v = VoiceAnnouncer()
        for (type in listOf(1, 2, 3)) {
            assertTrue(v.onProgress(0, 140.0, "Drive northwest.", type, lessChatty = true).isEmpty())
            assertTrue(v.onProgress(0, 30.0, "Drive northwest.", type, lessChatty = true).isEmpty())
        }
        assertTrue(v.onProgress(0, Double.NaN, turnLeft, left, lessChatty = true).isEmpty())
        assertTrue(v.onProgress(0, 140.0, "   ", left, lessChatty = true).isEmpty())
        assertEquals("0:near", v.onProgress(0, 140.0, turnLeft, left, lessChatty = true).single().key)
    }

    // ----------------------------------------------------------------------------------------
    // French phrasing helpers
    // ----------------------------------------------------------------------------------------

    @Test
    fun frenchDistance_metres() {
        assertEquals("450 mètres", frenchDistance(450.0))
        assertEquals("450 mètres", frenchDistance(449.6))
        assertEquals("400 mètres", frenchDistance(420.0))
        assertEquals("300 mètres", frenchDistance(280.0))
        assertEquals("200 mètres", frenchDistance(199.0))
        assertEquals("150 mètres", frenchDistance(150.0))
        assertEquals("140 mètres", frenchDistance(140.0))
        assertEquals("120 mètres", frenchDistance(120.0))
        assertEquals("50 mètres", frenchDistance(45.0))
        assertEquals("40 mètres", frenchDistance(44.0))
        assertEquals("40 mètres", frenchDistance(40.0))
        assertEquals("0 mètres", frenchDistance(0.0))
        assertEquals("0 mètres", frenchDistance(-12.0))
    }

    @Test
    fun frenchDistance_kilometres() {
        assertEquals("1 kilomètre", frenchDistance(996.0))
        assertEquals("1 kilomètre", frenchDistance(1000.0))
        assertEquals("1 kilomètre", frenchDistance(1200.0))
        assertEquals("1,5 kilomètre", frenchDistance(1250.0))
        assertEquals("1,5 kilomètre", frenchDistance(1499.0))
        assertEquals("2 kilomètres", frenchDistance(1750.0))
        assertEquals("2 kilomètres", frenchDistance(2000.0))
        assertEquals("2,5 kilomètres", frenchDistance(2500.0))
        assertEquals("4,5 kilomètres", frenchDistance(4300.0))
        assertEquals("10 kilomètres", frenchDistance(10000.0))
    }

    @Test
    fun frenchDistance_rejectsNonFiniteValues() {
        assertEquals("", frenchDistance(Double.NaN))
        assertEquals("", frenchDistance(Double.POSITIVE_INFINITY))
        assertEquals("", frenchDistance(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun maneuverSentence_prefixesTheDistanceOrSpeaksTheBareInstruction() {
        assertEquals("Dans 150 mètres, $turnLeft", maneuverSentence(150.0, turnLeft))
        assertEquals(turnLeft, maneuverSentence(null, turnLeft))
        assertEquals("", maneuverSentence(150.0, "   "))
        assertEquals("", maneuverSentence(Double.NaN, turnLeft))
    }

    @Test
    fun routeStartSentence_speaksDistanceAndRoundedDuration() {
        assertEquals("Itinéraire : 8,5 kilomètres, 10 minutes.", routeStartSentence(8600.0, 600.0, "fr-FR"))
        assertEquals("Route: 8.5 kilometers, 10 minutes.", routeStartSentence(8600.0, 600.0, "en-US"))
        assertEquals("Itinéraire : 900 mètres, 1 minute.", routeStartSentence(900.0, 20.0, "fr-FR"))
        assertEquals("Itinéraire : 12 kilomètres, 1 heure 5 minutes.", routeStartSentence(12000.0, 3900.0, "fr-FR"))
        assertEquals("Route: 40 kilometers, 2 hours.", routeStartSentence(40000.0, 7200.0, "en-GB"))
    }

    @Test
    fun routeStartSentence_rejectsUnusableInput() {
        assertEquals("", routeStartSentence(0.0, 600.0, "fr-FR"))
        assertEquals("", routeStartSentence(Double.NaN, 600.0, "fr-FR"))
        assertEquals("", routeStartSentence(-10.0, 600.0, "fr-FR"))
        assertEquals("", routeStartSentence(8600.0, 0.0, "fr-FR"))
    }
}
