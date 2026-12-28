package com.radarway.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Android [TextToSpeech] wrapper for turn-by-turn voice guidance.
 *
 * The spoken language follows the user's "directions language" setting ([setLanguage], an IETF
 * tag like `fr-FR` or `en-US`); the best installed voice of that language is picked automatically —
 * not the legacy low-quality default voice:
 *
 *  1. **quality** — `Voice.QUALITY_VERY_HIGH` > `HIGH` > `NORMAL` > `LOW`, +100 per step;
 *  2. **offline** — a voice that does not need the network gets +30, so at equal quality the
 *     on-device voice wins (and never goes silent without connectivity);
 *  3. **region** — a voice whose locale country matches the requested region (e.g. `FR` for
 *     `fr-FR`) gets +20;
 *  4. **name** — alphabetical, so the order is deterministic.
 *
 * On a phone with Google TTS this prefers the neural `fr-fr-x-frd-network` / `en-us-x-tpf-network`
 * high / very-high voices over the compact legacy `fr-FR` / `en-US` one.
 *
 * When the requested language is not available (result of `setLanguage` < `LANG_AVAILABLE`, or the
 * engine failed to initialise) [ready] stays `false` and [speak] / [stop] are no-ops — the app never
 * crashes because of a missing TTS engine. Every platform call is guarded (vendors' TTS engines
 * throw `IllegalStateException` / `RuntimeException` freely).
 *
 * All public methods are meant to be called from the main thread (same convention as
 * [AlertBeeper]); StateFlow updates are posted through a main-thread [Handler]. Call [shutdown]
 * when the speaker is no longer needed.
 */
class TtsSpeaker(context: Context, initialLanguageTag: String = "fr-FR") {

    private val appContext: Context = context.applicationContext ?: context

    private val handler = Handler(Looper.getMainLooper())

    private val _ready = MutableStateFlow(false)
    /** True once the engine is initialised, the current language is available and [shutdown] was not called. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _voiceName = MutableStateFlow<String?>(null)
    /**
     * Display name of the voice actually selected, e.g. `"fr-fr-x-frd-network (high)"`, or null
     * while the engine is not ready or when no voice entry could be applied (language-level
     * selection still works then).
     */
    val voiceName: StateFlow<String?> = _voiceName.asStateFlow()

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Audio focus manager used to duck music/radio while a spoken cue plays; null if unavailable. */
    private val audioManager: AudioManager? = try {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (_: Throwable) {
        null
    }

    /** Legacy (API < 26) focus callback; focus changes are ignored, we only hold transient duck focus. */
    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { }

    /** API 26+ focus request, built lazily once and reused. */
    @Volatile
    private var audioFocusRequest: AudioFocusRequest? = null

    /** True while we currently hold transient MAY_DUCK audio focus. */
    @Volatile
    private var hasAudioFocus: Boolean = false

    /** Utterance id currently playing (for filtering stale onDone callbacks after QUEUE_FLUSH). */
    @Volatile
    private var activeUtterance: String? = null

    /** The engine; null when construction itself failed. */
    @Volatile
    private var tts: TextToSpeech? = null

    /** True once `onInit` reported [TextToSpeech.SUCCESS]. */
    @Volatile
    private var initOk: Boolean = false

    /** True when the engine accepted the current language. Gates [speak]. */
    @Volatile
    private var languageAvailable: Boolean = false

    @Volatile
    private var shutDown: Boolean = false

    /** IETF language tag of the guidance (e.g. `fr-FR`); set by [setLanguage]. */
    @Volatile
    private var languageTag: String = normalizeTag(initialLanguageTag)

    /** Raw `Voice.name` requested through [selectVoice]; null = automatic best. Main thread only. */
    private var requestedVoice: String? = null

    /** Installed voices of the current language, best first (see the class ranking). Main thread only. */
    @Volatile
    private var voices: List<Voice> = emptyList()

    private var utteranceCounter: Long = 0L

    init {
        tts = try {
            // Post the init result so the field above is assigned and we are on the main looper.
            TextToSpeech(appContext) { status -> handler.post { applyInit(status) } }
        } catch (_: Throwable) {
            null
        }
        try {
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    releaseFocusIfCurrent(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    releaseFocusIfCurrent(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    releaseFocusIfCurrent(utteranceId)
                }
            })
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Language and voices (Settings)
    // ---------------------------------------------------------------------------------------

    /**
     * Changes the spoken language (IETF tag, e.g. `fr-FR`, `en-US`). Safe before or after the
     * engine is ready: the language and the best voice are (re)applied immediately when possible.
     */
    fun setLanguage(tag: String) {
        val normalized = normalizeTag(tag)
        if (normalized == languageTag) return
        languageTag = normalized
        requestedVoice = null
        voices = emptyList()
        if (shutDown) return
        val engine = tts ?: return
        if (!initOk) return
        onMain {
            if (!shutDown && tts === engine) applyLanguage(engine)
        }
    }

    /**
     * All installed voices of the current language, best first (see the class ranking), formatted
     * for display: e.g. `"fr-fr-x-frd-network · very high"`. Empty until the engine is ready.
     */
    fun availableVoices(): List<String> =
        voices.map { "${it.name.orEmpty()} · ${qualityWord(it.quality)}" }

    /**
     * Raw `Voice.name` ids of [availableVoices], in the same order — these are the values
     * [selectVoice] accepts (persist one of these in the Settings store).
     */
    fun availableVoiceIds(): List<String> = voices.map { it.name.orEmpty() }

    /**
     * Selects a specific voice by its raw `Voice.name` (one of [availableVoiceIds]), or null for
     * the automatic best. A name that is not among the installed voices of the language falls
     * back to the best one. Safe to call before the engine is ready: the choice is applied on init.
     */
    fun selectVoice(name: String?) {
        val normalized = name?.trim()?.takeIf { it.isNotEmpty() }
        requestedVoice = normalized
        if (shutDown) return
        val engine = tts ?: return
        if (!initOk || !languageAvailable) return
        onMain {
            if (!shutDown && tts === engine) loadVoicesAndApply(engine, normalized)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Playback
    // ---------------------------------------------------------------------------------------

    /**
     * Speaks [text] now, replacing anything still being spoken (QUEUE_FLUSH). No-op when the
     * engine is not ready, the language is unavailable, the text is blank or [shutdown] was called.
     */
    fun speak(text: String) {
        if (shutDown || !languageAvailable) return
        val engine = tts ?: return
        val sentence = text.trim()
        if (sentence.isEmpty()) return
        // Duck other media while speaking; a denied focus never prevents speaking.
        requestAudioFocus()
        try {
            engine.setSpeechRate(SPEECH_RATE)
            engine.setPitch(SPEECH_PITCH)
            engine.setAudioAttributes(audioAttributes)
            utteranceCounter++
            val utteranceId = UTTERANCE_PREFIX + utteranceCounter
            activeUtterance = utteranceId
            engine.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Throwable) {
            // TextToSpeech throws IllegalStateException once released or when the engine dies.
            activeUtterance = null
            abandonAudioFocus()
        }
    }

    /** Stops the utterance in progress, if any. */
    fun stop() {
        activeUtterance = null
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
        abandonAudioFocus()
    }

    /** Requests transient audio focus with ducking (API 26+ AudioFocusRequest, legacy below). */
    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        if (hasAudioFocus) return
        try {
            hasAudioFocus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = audioFocusRequest ?: AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
                    .setAudioAttributes(audioAttributes)
                    .setOnAudioFocusChangeListener { }
                    .build()
                    .also { audioFocusRequest = it }
                manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                manager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (_: Throwable) {
            hasAudioFocus = false
        }
    }

    /** Abandons the transient focus, if held. Never throws. */
    private fun abandonAudioFocus() {
        val wasHolding = hasAudioFocus
        hasAudioFocus = false
        if (!wasHolding) return
        val manager = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Throwable) {
        }
    }

    /** Completion/error callback: drop focus only if this is still the active utterance. */
    private fun releaseFocusIfCurrent(utteranceId: String?) {
        if (utteranceId != null && utteranceId == activeUtterance) activeUtterance = null
        if (activeUtterance == null) abandonAudioFocus()
    }

    /**
     * Stops playback and releases the engine: [ready] becomes false, [voiceName] null and every
     * later call is a no-op. The instance must not be used afterwards.
     */
    fun shutdown() {
        if (shutDown) return
        shutDown = true
        languageAvailable = false
        activeUtterance = null
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
        abandonAudioFocus()
        try {
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        try {
            handler.removeCallbacksAndMessages(null)
        } catch (_: Throwable) {
        }
        _ready.value = false
        _voiceName.value = null
    }

    // ---------------------------------------------------------------------------------------
    // Engine initialisation and voice selection
    // ---------------------------------------------------------------------------------------

    /** Runs on the main thread (posted from the TextToSpeech init callback). */
    private fun applyInit(status: Int) {
        val engine = tts ?: return
        if (shutDown) {
            // Initialised after shutdown() was called: release the engine we no longer use.
            try {
                engine.shutdown()
            } catch (_: Throwable) {
            }
            return
        }
        if (status != TextToSpeech.SUCCESS) {
            initOk = false
            languageAvailable = false
            _ready.value = false
            _voiceName.value = null
            Log.w(TAG, "TextToSpeech init failed: status=$status (engine bind refused — check the TTS_SERVICE <queries> entry)")
            return
        }
        initOk = true
        Log.i(TAG, "TextToSpeech initialised")
        applyLanguage(engine)
    }

    /** Applies [languageTag]: sets the language, checks availability and picks a voice. */
    private fun applyLanguage(engine: TextToSpeech) {
        val locale = Locale.forLanguageTag(languageTag)
        val languageResult = try {
            engine.setLanguage(locale)
        } catch (_: Throwable) {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (languageResult < TextToSpeech.LANG_AVAILABLE) {
            // No voice for this language on the device: stay silent rather than speak in a wrong one.
            languageAvailable = false
            voices = emptyList()
            _ready.value = false
            _voiceName.value = null
            Log.w(TAG, "TextToSpeech: no voice for $languageTag (result=$languageResult)")
            return
        }
        languageAvailable = true
        try {
            engine.setAudioAttributes(audioAttributes)
        } catch (_: Throwable) {
        }
        loadVoicesAndApply(engine, requestedVoice)
        _ready.value = true
    }

    /**
     * Loads the installed voices of [languageTag], ranks them, applies the requested voice (or the
     * best one), and publishes its display name. Falls back to the next best voice when `setVoice`
     * fails; when no voice entry can be applied the language-level selection stands.
     */
    private fun loadVoicesAndApply(engine: TextToSpeech, requested: String?) {
        val code = languageCode(languageTag)
        val region = regionCode(languageTag)
        val all = try {
            engine.voices
        } catch (_: Throwable) {
            null
        }
        val ranked = all.orEmpty()
            .filter { voice ->
                try {
                    voice.locale?.language?.lowercase(Locale.ROOT) == code
                } catch (_: Throwable) {
                    false
                }
            }
            .sortedWith(voiceOrder(region))
        voices = ranked

        val candidates = if (requested != null) {
            val match = ranked.firstOrNull { it.name == requested }
            if (match != null) listOf(match) + ranked.filter { it.name != requested } else ranked
        } else {
            ranked
        }
        var applied: Voice? = null
        for (voice in candidates) {
            val ok = try {
                engine.setVoice(voice) == TextToSpeech.SUCCESS
            } catch (_: Throwable) {
                false
            }
            if (ok) {
                applied = voice
                break
            }
        }
        _voiceName.value = applied?.let { "${it.name.orEmpty()} (${qualityWord(it.quality)})" }
    }

    /** Runs [block] now when already on the main thread, otherwise posts it to the main looper. */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    companion object {
        private const val TAG = "RadarWayTts"
        private const val SPEECH_RATE = 1.0f
        private const val SPEECH_PITCH = 1.0f
        private const val UTTERANCE_PREFIX = "radarway-"

        /** Ranking weights: one quality step is worth +100, offline +30, matching region +20. */
        private const val QUALITY_STEP_SCORE = 100
        private const val OFFLINE_BONUS = 30
        private const val REGION_BONUS = 20

        internal fun normalizeTag(tag: String?): String {
            val cleaned = tag?.trim()?.replace('_', '-').orEmpty()
            if (cleaned.isEmpty()) return "fr-FR"
            val parts = cleaned.split('-')
            return if (parts.size >= 2) {
                parts[0].lowercase(Locale.ROOT) + "-" + parts[1].uppercase(Locale.ROOT)
            } else {
                parts[0].lowercase(Locale.ROOT)
            }
        }

        internal fun languageCode(tag: String): String = tag.substringBefore('-').lowercase(Locale.ROOT)

        internal fun regionCode(tag: String): String? =
            tag.substringAfter('-', "").takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)

        /**
         * Score of a candidate voice: quality (+100 per step, LOW = 0 … VERY_HIGH = 300), then
         * +30 when it works offline, +20 when its locale country matches [preferredCountry].
         */
        internal fun voiceScore(quality: Int, networkRequired: Boolean, country: String?, preferredCountry: String? = null): Int {
            val qualityScore = when (quality) {
                Voice.QUALITY_VERY_HIGH -> 3 * QUALITY_STEP_SCORE
                Voice.QUALITY_HIGH -> 2 * QUALITY_STEP_SCORE
                Voice.QUALITY_NORMAL -> QUALITY_STEP_SCORE
                Voice.QUALITY_LOW -> 0
                else -> 0
            }
            val offlineScore = if (networkRequired) 0 else OFFLINE_BONUS
            val regionScore = if (preferredCountry != null && country.equals(preferredCountry, ignoreCase = true)) {
                REGION_BONUS
            } else {
                0
            }
            return qualityScore + offlineScore + regionScore
        }

        /** Human word for a [Voice.getQuality] value, as shown in the Settings picker. */
        internal fun qualityWord(quality: Int): String = when (quality) {
            Voice.QUALITY_VERY_HIGH -> "very high"
            Voice.QUALITY_HIGH -> "high"
            Voice.QUALITY_NORMAL -> "normal"
            Voice.QUALITY_LOW -> "low"
            else -> "unknown"
        }

        /** Best first: highest score, then name ascending. */
        private fun voiceOrder(preferredCountry: String?): Comparator<Voice> = Comparator { a, b ->
            val byScore = voiceScore(b.quality, b.isNetworkConnectionRequired, b.locale?.country, preferredCountry)
                .compareTo(voiceScore(a.quality, a.isNetworkConnectionRequired, a.locale?.country, preferredCountry))
            if (byScore != 0) byScore else a.name.orEmpty().compareTo(b.name.orEmpty())
        }
    }
}
