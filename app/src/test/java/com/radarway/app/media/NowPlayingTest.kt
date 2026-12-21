package com.radarway.app.media

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingTest {

    @Test
    fun line_joinsTitleAndArtist() {
        assertEquals("Bohemian Rhapsody — Queen", NowPlaying("Bohemian Rhapsody", "Queen").line)
        assertEquals("Just a title", NowPlaying("Just a title", "").line)
        assertEquals("Just a title", NowPlaying("Just a title", "   ").line)
    }

    @Test
    fun actions_fullMask_offersAllThreeButtons() {
        val mask = PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT
        val a = TransportActions.fromMask(mask)
        assertTrue(a.previous)
        assertTrue(a.playPause)
        assertTrue(a.next)
    }

    @Test
    fun actions_playPauseAlsoDerivedFromSeparatePlayOrPause() {
        assertTrue(TransportActions.fromMask(PlaybackState.ACTION_PLAY).playPause)
        assertTrue(TransportActions.fromMask(PlaybackState.ACTION_PAUSE).playPause)
        assertFalse(TransportActions.fromMask(PlaybackState.ACTION_PLAY).next)
        assertFalse(TransportActions.fromMask(PlaybackState.ACTION_PAUSE).previous)
    }

    @Test
    fun actions_skipFlagsOnlyWhenAdvertised() {
        val nextOnly = TransportActions.fromMask(PlaybackState.ACTION_SKIP_TO_NEXT)
        assertTrue(nextOnly.next)
        assertFalse(nextOnly.previous)
        assertFalse(nextOnly.playPause)

        val prevOnly = TransportActions.fromMask(PlaybackState.ACTION_SKIP_TO_PREVIOUS)
        assertTrue(prevOnly.previous)
        assertFalse(prevOnly.next)
        assertFalse(prevOnly.playPause)

        val stopOnly = TransportActions.fromMask(PlaybackState.ACTION_STOP)
        assertFalse(stopOnly.previous)
        assertFalse(stopOnly.playPause)
        assertFalse(stopOnly.next)
    }

    @Test
    fun actions_unknownMaskStillOffersPlayPause() {
        val unknown = TransportActions.fromMask(0L)
        assertTrue(unknown.playPause)
        assertFalse(unknown.previous)
        assertFalse(unknown.next)
    }

    @Test
    fun timeText_formatsMinutesAndHours() {
        assertEquals("0:01", NowPlayingFormat.timeText(1_000L))
        assertEquals("0:59", NowPlayingFormat.timeText(59_999L))
        assertEquals("1:00", NowPlayingFormat.timeText(60_000L))
        assertEquals("3:45", NowPlayingFormat.timeText(225_000L))
        assertEquals("1:00:00", NowPlayingFormat.timeText(3_600_000L))
        assertEquals("1:02:03", NowPlayingFormat.timeText(3_723_000L))
        assertEquals(null, NowPlayingFormat.timeText(0L))
        assertEquals(null, NowPlayingFormat.timeText(-5_000L))
    }

    @Test
    fun progressText_combinesPositionAndDuration() {
        assertEquals("1:12 / 3:45", NowPlayingFormat.progressText(72_000L, 225_000L))
        assertEquals("0:00 / 3:45", NowPlayingFormat.progressText(0L, 225_000L))
        // Live stream (no duration): position only.
        assertEquals("1:12", NowPlayingFormat.progressText(72_000L, 0L))
        assertEquals("1:12", NowPlayingFormat.progressText(72_000L, -1L))
        // Only a duration.
        assertEquals("3:45", NowPlayingFormat.progressText(null, 225_000L))
        assertEquals(null, NowPlayingFormat.progressText(null, 0L))
        assertEquals(null, NowPlayingFormat.progressText(-1L, 0L))
    }

    @Test
    fun fraction_clampsAndNeedsADuration() {
        assertEquals(0.5f, NowPlayingFormat.fraction(50_000L, 100_000L)!!, 0.0001f)
        assertEquals(0f, NowPlayingFormat.fraction(0L, 100_000L)!!, 0.0001f)
        assertEquals(1f, NowPlayingFormat.fraction(150_000L, 100_000L)!!, 0.0001f)
        assertEquals(null, NowPlayingFormat.fraction(50_000L, 0L))
        assertEquals(null, NowPlayingFormat.fraction(50_000L, -10L))
    }

    @Test
    fun positionAt_extrapolatesOnlyWhilePlaying() {
        val playing = NowPlaying(
            title = "T",
            isPlaying = true,
            positionMs = 30_000L,
            durationMs = 100_000L,
            positionUpdatedAtElapsedMs = 1_000L
        )
        // 5 s later: 35 s; beyond the duration it clamps; before the stamp it stays.
        assertEquals(35_000L, playing.positionAt(6_000L))
        assertEquals(100_000L, playing.positionAt(200_000L))
        assertEquals(30_000L, playing.positionAt(500L))

        val paused = playing.copy(isPlaying = false)
        assertEquals(30_000L, paused.positionAt(60_000L))

        val noDuration = NowPlaying(title = "Live", isPlaying = true, positionMs = 10_000L, durationMs = 0L, positionUpdatedAtElapsedMs = 1_000L)
        assertEquals(14_000L, noDuration.positionAt(5_000L))
    }
}
