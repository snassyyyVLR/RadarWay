package com.radarway.app.audio

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.radarway.app.core.AlertSound
import com.radarway.app.core.ProximityLevel

/**
 * Plays proximity alert sounds and vibrations.
 *
 * Sounds are synthesised with [ToneGenerator] (no asset files needed); [AlertSound.NOTIFICATION]
 * and [AlertSound.ALARM_CLOCK] prefer the system ringtone of the matching type and fall back to
 * tones when no ringtone is available. [AlertSound.SILENT] plays nothing but still vibrates when
 * asked to.
 *
 * All public methods are main-thread safe (call them from the main thread, as the UI/beeper
 * loop does). Every Android call is wrapped so that a missing audio device, a revoked
 * permission or a vendor ROM quirk can never crash the app; a failed sound degrades to vibration.
 *
 * While an audible alert plays, the MEDIA stream volume is temporarily raised to its maximum
 * and restored to the user's previous level once the beep has finished (or immediately on
 * [stop]/[release]). Alerts must be audible over music without permanently changing the
 * user's volume; when the stream was already at maximum it is never touched.
 *
 * Call [release] when done (for example from `ViewModel.onCleared`).
 */
class AlertBeeper(context: Context) {

    private val appContext: Context = context.applicationContext

    private val handler = Handler(Looper.getMainLooper())

    /** Lazily created, reused across beeps. Null when the device has no usable tone generator. */
    private var toneGen: ToneGenerator? = null
    private var toneGenFailed = false

    /** Pending delayed tone steps of the current pattern (double beep, siren, alarm). */
    private val pending = ArrayList<Runnable>()

    /** Currently playing system ringtone, if any (stopped before the next sound). */
    private var ringtone: Ringtone? = null

    /**
     * User's MEDIA stream volume saved before a temporary boost; null when no boost is active.
     * Only sampled while null, so a beep arriving during an active boost never overwrites the
     * pre-alert volume with the boosted one.
     */
    private var originalMediaVolume: Int? = null

    /**
     * Incremented for every audible [play]. Delayed and ringtone-completion restore callbacks
     * capture this token so a stale callback from an earlier beep cannot cut a later one short.
     */
    private var volumeBoostToken = 0

    /** Restores [originalMediaVolume] once the beep's estimated duration has elapsed. */
    private val restoreVolumeRunnable = Runnable { restoreMediaVolume() }

    @Volatile
    private var released = false

    /**
     * Plays [sound] for an alert at [level] and, when [vibrate] is true, vibrates with the
     * level's pattern.
     *
     * @param sound the sound to play; [AlertSound.SILENT] plays no tone.
     * @param level severity, used for the vibration pattern.
     * @param vibrate whether to vibrate together with the sound.
     */
    fun play(sound: AlertSound, level: ProximityLevel, vibrate: Boolean) {
        if (released) return
        try {
            cancelPendingTones()
            stopRingtone()
            if (sound != AlertSound.SILENT) {
                // Raise MEDIA volume for the duration of the alert; never when silent.
                boostMediaVolume()
                scheduleMediaVolumeRestore()
                playSound(sound)
            }
        } catch (t: Throwable) {
            // Never let an audio failure surface to the caller.
        }
        if (vibrate) vibrate(level)
    }

    /** Stops any tone or ringtone that is currently playing (pending delayed steps included). */
    fun stop() {
        try {
            cancelPendingTones()
            stopRingtone()
        } catch (_: Throwable) {
        }
        restoreMediaVolume()
    }

    /** Stops playback and releases the [ToneGenerator]. The instance must not be used afterwards. */
    fun release() {
        // Restore the user's volume before the beeper is marked unusable.
        restoreMediaVolume()
        released = true
        stop()
        try {
            toneGen?.release()
        } catch (_: Throwable) {
        }
        toneGen = null
        try {
            handler.removeCallbacksAndMessages(null)
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Tone / ringtone playback
    // ---------------------------------------------------------------------------------------

    private fun playSound(sound: AlertSound) {
        when (sound) {
            AlertSound.CLASSIC_BEEP -> {
                tone(ToneGenerator.TONE_PROP_BEEP, 200)
            }
            AlertSound.DOUBLE_BEEP -> {
                tone(ToneGenerator.TONE_PROP_BEEP, 120)
                toneLater(220, ToneGenerator.TONE_PROP_BEEP, 120)
            }
            AlertSound.HIGH_PITCH -> {
                tone(ToneGenerator.TONE_SUP_RINGTONE, 350)
            }
            AlertSound.LOW_PITCH -> {
                tone(ToneGenerator.TONE_CDMA_LOW_L, 450)
            }
            AlertSound.SIREN -> {
                // Rising two-step "siren".
                tone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 350)
                toneLater(380, ToneGenerator.TONE_SUP_RINGTONE, 350)
            }
            AlertSound.ALARM -> {
                // Rapid alternating two-tone alarm.
                tone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 250)
                toneLater(270, ToneGenerator.TONE_CDMA_ABBR_ALERT, 250)
                toneLater(540, ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 250)
                toneLater(810, ToneGenerator.TONE_CDMA_ABBR_ALERT, 250)
            }
            AlertSound.NOTIFICATION -> {
                if (!playSystemRingtone(RingtoneManager.TYPE_NOTIFICATION)) {
                    tone(ToneGenerator.TONE_PROP_ACK, 300)
                }
            }
            AlertSound.ALARM_CLOCK -> {
                if (!playSystemRingtone(RingtoneManager.TYPE_ALARM)) {
                    tone(ToneGenerator.TONE_CDMA_ALERT_NETWORK_LITE, 600)
                }
            }
            AlertSound.SILENT -> Unit
        }
    }

    private fun tone(toneType: Int, durationMs: Int) {
        val gen = toneGenerator() ?: return
        try {
            gen.startTone(toneType, durationMs)
        } catch (_: RuntimeException) {
            // ToneGenerator can throw IllegalStateException / RuntimeException when the audio
            // server rejects the request (device in a call, audio focus denied...). Ignore.
        }
    }

    private fun toneLater(delayMs: Long, toneType: Int, durationMs: Int) {
        if (released) return
        val runnable = Runnable {
            if (!released) tone(toneType, durationMs)
        }
        pending += runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingTones() {
        for (r in pending) handler.removeCallbacks(r)
        pending.clear()
    }

    private fun toneGenerator(): ToneGenerator? {
        toneGen?.let { return it }
        if (toneGenFailed) return null
        return try {
            // STREAM_MUSIC on purpose: the notification stream is muted when the phone is on
            // vibrate-only, and RadarWay's beeps must stay audible in that mode.
            ToneGenerator(AudioManager.STREAM_MUSIC, TONE_VOLUME).also { toneGen = it }
        } catch (_: RuntimeException) {
            // RuntimeException is what ToneGenerator throws when it cannot initialise.
            toneGenFailed = true
            null
        }
    }

    /**
     * Plays the system ringtone of [ringtoneType] if one exists and can be played.
     * @return true when a ringtone started playing.
     */
    private fun playSystemRingtone(ringtoneType: Int): Boolean {
        return try {
            val uri = RingtoneManager.getDefaultUri(ringtoneType) ?: return false
            val rt = RingtoneManager.getRingtone(appContext, uri) ?: return false
            // Route system sounds over the media stream so they also play in vibrate-only mode.
            rt.audioAttributes = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            // The volume restore is time-based (scheduleMediaVolumeRestore), not tied to the
            // ringtone completion callback (Ringtone has no such public listener).
            rt.play()
            ringtone = rt
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun stopRingtone() {
        val rt = ringtone ?: return
        ringtone = null
        try {
            if (rt.isPlaying) rt.stop()
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Temporary volume boost
    // ---------------------------------------------------------------------------------------

    /**
     * Raises [AudioManager.STREAM_MUSIC] to its maximum so the alert is audible over music.
     *
     * The current volume is sampled and saved in [originalMediaVolume] only when no boost is
     * already active, so back-to-back beeps keep the user's pre-alert volume. Uses flag 0 so no
     * system volume popup is shown. Every AudioManager call is guarded: a SecurityException
     * (Do Not Disturb / device policy) or a vendor ROM RuntimeException must never prevent the
     * tone or vibration from happening.
     */
    private fun boostMediaVolume() {
        volumeBoostToken++
        try {
            if (originalMediaVolume != null) return
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return
            val current = try {
                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            } catch (_: Throwable) {
                return
            }
            val max = try {
                audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            } catch (_: Throwable) {
                return
            }
            // Already at maximum (or a nonsensical reading): leave the volume untouched.
            if (current < 0 || max <= 0 || current >= max) return
            originalMediaVolume = current
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)
            } catch (_: Throwable) {
                // The boost failed, so there is nothing to restore later.
                originalMediaVolume = null
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * (Re)schedules [restoreVolumeRunnable] [RESTORE_AFTER_MS] from now. A new beep cancels the
     * previous schedule and starts a fresh one, keeping the saved [originalMediaVolume].
     */
    private fun scheduleMediaVolumeRestore() {
        try {
            handler.removeCallbacks(restoreVolumeRunnable)
            if (originalMediaVolume != null) {
                handler.postDelayed(restoreVolumeRunnable, RESTORE_AFTER_MS)
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Puts [AudioManager.STREAM_MUSIC] back to the saved [originalMediaVolume] and clears the
     * saved state. Does nothing when no boost was applied, so the user's volume is never touched
     * when it was already at maximum; safe to call from [stop], [release], the delayed restore
     * and the ringtone completion callback.
     */
    private fun restoreMediaVolume() {
        try {
            handler.removeCallbacks(restoreVolumeRunnable)
        } catch (_: Throwable) {
        }
        val original = originalMediaVolume ?: return
        originalMediaVolume = null
        try {
            val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
        } catch (_: Throwable) {
            // SecurityException / vendor ROM failure: give up quietly rather than crash.
        }
    }

    /** Restores only if no newer audible [play] has superseded the beep that scheduled this. */
    private fun restoreMediaVolumeIfCurrent(token: Int) {
        if (token != volumeBoostToken) return
        restoreMediaVolume()
    }

    // ---------------------------------------------------------------------------------------
    // Vibration
    // ---------------------------------------------------------------------------------------

    private fun vibrate(level: ProximityLevel) {
        try {
            val pattern = vibrationPattern(level)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator()?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator()?.vibrate(pattern, -1)
            }
        } catch (_: Throwable) {
            // SecurityException (permission missing/revoked) or a vendor ROM failure: ignore.
        }
    }

    private fun vibrator(): Vibrator? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        /** ToneGenerator volume (0..100). Notification stream volume still applies on top. */
        private const val TONE_VOLUME = 90

        /**
         * Delay after which the temporary MEDIA volume boost is undone. Covers the longest tone
         * pattern (~1060 ms) with a margin; system ringtones also restore from their completion
         * callback, this is the upper bound for them as well.
         */
        private const val RESTORE_AFTER_MS = 2500L

        /**
         * Vibration waveform (alternating off/on durations in milliseconds; first value is the
         * delay before vibrating). RED is the most insistent.
         */
        fun vibrationPattern(level: ProximityLevel): LongArray = when (level) {
            ProximityLevel.RED -> longArrayOf(0L, 250L, 100L, 250L)
            ProximityLevel.ORANGE -> longArrayOf(0L, 200L, 100L, 200L)
            ProximityLevel.YELLOW -> longArrayOf(0L, 150L)
            ProximityLevel.GREEN -> longArrayOf(0L, 60L)
        }
    }
}
