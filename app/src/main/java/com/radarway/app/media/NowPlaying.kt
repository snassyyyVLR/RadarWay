package com.radarway.app.media

import android.graphics.Bitmap
import android.media.session.PlaybackState
import java.util.Locale

/** What the Now Playing banner shows about the current media session. */
data class NowPlaying(
    val title: String,
    val artist: String = "",
    val isPlaying: Boolean = false,
    val packageName: String = "",
    val actions: TransportActions = TransportActions(),
    /** Playback position (ms) at [positionUpdatedAtElapsedMs]. */
    val positionMs: Long = 0L,
    /** Track duration (ms), or <= 0 when the session does not report one. */
    val durationMs: Long = 0L,
    /** `SystemClock.elapsedRealtime()` when [positionMs] was valid (0 when unknown). */
    val positionUpdatedAtElapsedMs: Long = 0L,
    /** Album cover from the session metadata (small bitmap), or null when the player gives none. */
    val art: Bitmap? = null
) {
    /** "Title — Artist", or just the title when the session gives no artist. */
    val line: String get() = if (artist.isBlank()) title else "$title — $artist"

    /**
     * Current playback position at [nowElapsedRealtimeMs]: while playing, the position reported by
     * the session plus the time elapsed since it was reported (clamped to the duration when known).
     */
    fun positionAt(nowElapsedRealtimeMs: Long): Long {
        var pos = positionMs.coerceAtLeast(0L)
        if (isPlaying && positionUpdatedAtElapsedMs > 0L) {
            val dt = (nowElapsedRealtimeMs - positionUpdatedAtElapsedMs).coerceAtLeast(0L)
            pos += dt
        }
        if (durationMs > 0L) pos = pos.coerceIn(0L, durationMs)
        return pos
    }
}

/** Formatting helpers for the Now Playing banner timestamps (pure, JVM-testable). */
object NowPlayingFormat {
    /** "m:ss" or "h:mm:ss" for a media time; null when unknown (<= 0). */
    fun timeText(ms: Long): String? {
        if (ms <= 0L) return null
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    /**
     * "1:12 / 3:45" when both position and duration are known, "1:12" when only the position is
     * known (live streams), or null when nothing usable is available.
     */
    fun progressText(positionMs: Long?, durationMs: Long?): String? {
        val pos = positionMs?.takeIf { it >= 0L }?.let { timeText(it) ?: "0:00" }
        val dur = durationMs?.let { timeText(it) }
        return when {
            pos != null && dur != null -> "$pos / $dur"
            pos != null -> pos
            dur != null -> dur
            else -> null
        }
    }

    /** Progress fraction in 0..1 for a progress bar, or null when the duration is unknown. */
    fun fraction(positionMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0L) return null
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

/** Which transport controls a media session advertises. */
data class TransportActions(
    val previous: Boolean = false,
    val playPause: Boolean = false,
    val next: Boolean = false
) {
    companion object {
        /**
         * Maps a `PlaybackState.actions` bitmask to the three buttons the banner offers.
         * Play/pause is offered when the session advertises ACTION_PLAY_PAUSE, ACTION_PLAY or
         * ACTION_PAUSE; when the mask is completely unknown (0) play/pause is still offered
         * (most players accept it), previous/next only when advertised.
         */
        fun fromMask(actions: Long): TransportActions {
            if (actions == 0L) return TransportActions(previous = false, playPause = true, next = false)
            val previous = (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L
            val next = (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L
            val playPause = (actions and PlaybackState.ACTION_PLAY_PAUSE) != 0L ||
                (actions and PlaybackState.ACTION_PLAY) != 0L ||
                (actions and PlaybackState.ACTION_PAUSE) != 0L
            return TransportActions(previous = previous, playPause = playPause, next = next)
        }
    }
}
