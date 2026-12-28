package com.radarway.app.nav

import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One spoken cue: [key] identifies it for de-duplication, [text] is the sentence to speak. */
data class VoiceCue(val key: String, val text: String)

/**
 * Decides which announcements to speak while navigating and in which words.
 *
 * Stateful and deterministic (no clock, no Android): feed it the same progress tick the HUD gets —
 * once per tick (about 1 Hz, maybe 10 Hz), it is idempotent per tier so repeated ticks are free.
 *
 * The manoeuvre announced is the one at the END of the current step, i.e. the one
 * `distanceToManeuverMeters` counts down to. For each step index up to three cues are produced,
 * once each, as the distance shrinks:
 *  - `<= farMeters`  → `"$stepIndex:far"`  ("Dans 450 mètres, …")
 *  - `<= nearMeters` → `"$stepIndex:near"` ("Dans 150 mètres, …")
 *  - `<= nowMeters`  → `"$stepIndex:now"`  (the bare instruction, no distance)
 *
 * Coalescing: when several tiers are crossed at once — the first tick of a step is already close,
 * or the driver jumped past a threshold between two ticks — only the most urgent tier is spoken
 * and the looser ones are marked done. First seen at 120 m therefore speaks the near cue only,
 * never a late "in 450 m" followed by "in 150 m".
 *
 * Start manoeuvres (Valhalla types 1–3: START, START_RIGHT, START_LEFT) never produce tier cues;
 * arrival is handled separately through `arrived == true`, which produces the single cue
 * `"arrived:<stepIndex>"` once per step index.
 *
 * [language] is the user's "directions language" (IETF tag, e.g. `fr-FR`, `en-US`); Valhalla
 * already returns the instruction text in that language, this class only builds the surrounding
 * "In 300 meters, …" / arrival phrases. Unknown languages fall back to English phrasing.
 *
 * Changing [onProgress]'s `stepIndex` (forward, or back to an earlier index after a reroute)
 * resets the tier state; [reset] forgets everything (new route / nav stopped).
 *
 * Less-chatty mode (`lessChatty = true` on [onProgress]): the early `far` tier is skipped, only
 * the `near` cue (with the same distance threshold) and the `now` cue at the manoeuvre are
 * spoken, plus the arrival cue. The far tier is simply not considered in this mode — it is neither
 * spoken nor marked as done — so a step that skips its far cue still speaks its near and now cues,
 * and switching back to normal mid-step can still produce the far cue once. Coalescing and
 * de-duplication are unchanged: crossing near and now in one tick speaks only `now`.
 *
 * Pure Kotlin, no Android: unit-testable on the JVM.
 */
class VoiceAnnouncer(
    private val farMeters: Double = DEFAULT_FAR_METERS,
    private val nearMeters: Double = 150.0,
    private val nowMeters: Double = 40.0,
    /** IETF language tag of the spoken guidance; the routes must be requested in the same language. */
    @Volatile var language: String = "fr-FR"
) {
    /** (tier name, distance threshold) pairs; expected in descending threshold order. */
    private val tiers: List<Pair<String, Double>> = listOf(
        TIER_FAR to farMeters,
        TIER_NEAR to nearMeters,
        TIER_NOW to nowMeters
    )

    /** Step index the de-duplication state below belongs to; null before the first tick / after [reset]. */
    private var currentStep: Int? = null

    /** Tiers already spoken (or skipped) for [currentStep]. */
    private val spokenTiers = HashSet<String>()

    /** Whether the arrival sentence was already produced for [currentStep]. */
    private var arrivalSpoken = false

    /**
     * Call once per navigation tick (about 1 Hz, maybe 10 Hz — idempotent per tier).
     *
     * @param stepIndex current step index (`NavMath.progress().currentStepIndex`).
     * @param distanceToManeuverMeters distance to the end of the CURRENT step (the upcoming manoeuvre).
     * @param instruction the current step text in the directions language, e.g.
     *   "Tournez à gauche sur Rue des Ramoneds."
     * @param maneuverType Valhalla manoeuvre type of the current step (see `ManeuverType`).
     * @param arrived true once the driver reached the destination ([VoiceAnnouncer] then emits the
     *   arrival cue once per step index).
     * @param lessChatty true → skip the early `far` cue; speak only the `near` cue (when the
     *   distance reaches its threshold) and the `now` cue at the manoeuvre (plus arrival). Defaults
     *   to false, which keeps the normal three-tier behaviour.
     * @return the cues to speak now (possibly empty; at most one per tick).
     */
    fun onProgress(
        stepIndex: Int,
        distanceToManeuverMeters: Double,
        instruction: String,
        maneuverType: Int,
        arrived: Boolean = false,
        lessChatty: Boolean = false
    ): List<VoiceCue> {
        if (currentStep != stepIndex) {
            currentStep = stepIndex
            spokenTiers.clear()
            arrivalSpoken = false
        }

        if (arrived) {
            if (arrivalSpoken) return emptyList()
            arrivalSpoken = true
            // The driver is there: no manoeuvre cue may follow for this step.
            for ((name, _) in tiers) spokenTiers.add(name)
            return listOf(VoiceCue("arrived:$stepIndex", arrivalText(language)))
        }

        // Nonsense input never produces a cue and never consumes a tier.
        if (!distanceToManeuverMeters.isFinite()) return emptyList()
        if (maneuverType == MANEUVER_START ||
            maneuverType == MANEUVER_START_RIGHT ||
            maneuverType == MANEUVER_START_LEFT
        ) {
            return emptyList()
        }
        val spokenInstruction = instruction.trim()
        if (spokenInstruction.isEmpty()) return emptyList()

        // Mark every crossed tier as done, but only announce the most urgent one of this tick.
        // In less-chatty mode the far tier is ignored entirely: neither announced nor consumed,
        // so the near and now tiers stay armed and are announced as usual.
        var chosen: String? = null
        var chosenThreshold = Double.POSITIVE_INFINITY
        for ((name, threshold) in tiers) {
            if (lessChatty && name == TIER_FAR) continue
            if (distanceToManeuverMeters <= threshold && spokenTiers.add(name)) {
                if (threshold <= chosenThreshold) {
                    chosen = name
                    chosenThreshold = threshold
                }
            }
        }
        return when (chosen) {
            null -> emptyList()
            TIER_NOW -> listOf(VoiceCue("$stepIndex:$TIER_NOW", maneuverSentence(null, spokenInstruction, language)))
            else -> listOf(VoiceCue("$stepIndex:$chosen", maneuverSentence(distanceToManeuverMeters, spokenInstruction, language)))
        }
    }

    /** Forgets all de-duplication state (new route / reroute / navigation stopped). */
    fun reset() {
        currentStep = null
        spokenTiers.clear()
        arrivalSpoken = false
    }

    companion object {
        const val TIER_FAR = "far"
        const val TIER_NEAR = "near"
        const val TIER_NOW = "now"

        /** Default far threshold (metres): first tier announcement before the manoeuvre. */
        const val DEFAULT_FAR_METERS = 450.0

        /** Spoken once when the destination is reached (French default). */
        const val ARRIVAL_TEXT = "Vous êtes arrivé à destination."
    }
}

/** Valhalla `DirectionsType` start codes (START, START_RIGHT, START_LEFT) — never announced. */
private const val MANEUVER_START = 1
private const val MANEUVER_START_RIGHT = 2
private const val MANEUVER_START_LEFT = 3

/** Per-language spoken templates. */
private data class SpeechWords(
    /** "In {d}, " prefix; {d} is the spoken distance. */
    val prefix: String,
    val arrival: String,
    /** Route summary at the start of guidance: {d} = distance, {t} = duration. */
    val routeStart: String = "Route: {d}, {t}.",
    val minuteOne: String = "minute",
    val minuteMany: String = "minutes",
    val hourOne: String = "hour",
    val hourMany: String = "hours",
    val metreMany: String,
    val kmOne: String,
    val kmMany: String,
    val decimalComma: Boolean,
    val testSentence: String
)

private val SPEECH_WORDS: Map<String, SpeechWords> = mapOf(
    "fr" to SpeechWords(
        prefix = "Dans {d}, ",
        arrival = "Vous êtes arrivé à destination.",
        routeStart = "Itinéraire : {d}, {t}.",
        minuteOne = "minute",
        minuteMany = "minutes",
        hourOne = "heure",
        hourMany = "heures",
        metreMany = "mètres",
        kmOne = "kilomètre",
        kmMany = "kilomètres",
        decimalComma = true,
        testSentence = "Guidage vocal activé. Tournez à gauche dans 300 mètres."
    ),
    "en" to SpeechWords(
        prefix = "In {d}, ",
        arrival = "You have arrived at your destination.",
        metreMany = "meters",
        kmOne = "kilometer",
        kmMany = "kilometers",
        decimalComma = false,
        testSentence = "Voice guidance enabled. Turn left in 300 meters."
    ),
    "de" to SpeechWords(
        prefix = "In {d}, ",
        arrival = "Sie haben Ihr Ziel erreicht.",
        routeStart = "Route: {d}, {t}.",
        minuteOne = "Minute",
        minuteMany = "Minuten",
        hourOne = "Stunde",
        hourMany = "Stunden",
        metreMany = "Metern",
        kmOne = "Kilometer",
        kmMany = "Kilometern",
        decimalComma = false,
        testSentence = "Sprachführung aktiviert. In 300 Metern links abbiegen."
    ),
    "es" to SpeechWords(
        prefix = "En {d}, ",
        arrival = "Ha llegado a su destino.",
        routeStart = "Ruta: {d}, {t}.",
        minuteOne = "minuto",
        minuteMany = "minutos",
        hourOne = "hora",
        hourMany = "horas",
        metreMany = "metros",
        kmOne = "kilómetro",
        kmMany = "kilómetros",
        decimalComma = false,
        testSentence = "Guía por voz activada. Gire a la izquierda en 300 metros."
    ),
    "it" to SpeechWords(
        prefix = "Tra {d}, ",
        arrival = "Hai raggiunto la destinazione.",
        routeStart = "Percorso: {d}, {t}.",
        minuteOne = "minuto",
        minuteMany = "minuti",
        hourOne = "ora",
        hourMany = "ore",
        metreMany = "metri",
        kmOne = "chilometro",
        kmMany = "chilometri",
        decimalComma = false,
        testSentence = "Guida vocale attivata. Svolta a sinistra tra 300 metri."
    ),
    "pt" to SpeechWords(
        prefix = "Em {d}, ",
        arrival = "Chegou ao seu destino.",
        routeStart = "Rota: {d}, {t}.",
        minuteOne = "minuto",
        minuteMany = "minutos",
        hourOne = "hora",
        hourMany = "horas",
        metreMany = "metros",
        kmOne = "quilómetro",
        kmMany = "quilómetros",
        decimalComma = true,
        testSentence = "Guia de voz ativada. Vire à esquerda em 300 metros."
    ),
    "nl" to SpeechWords(
        prefix = "Over {d}, ",
        arrival = "U bent op uw bestemming aangekomen.",
        routeStart = "Route: {d}, {t}.",
        minuteOne = "minuut",
        minuteMany = "minuten",
        hourOne = "uur",
        hourMany = "uur",
        metreMany = "meter",
        kmOne = "kilometer",
        kmMany = "kilometer",
        decimalComma = false,
        testSentence = "Spraakbegeleiding ingeschakeld. Over 300 meter linksaf."
    ),
    "pl" to SpeechWords(
        prefix = "Za {d}, ",
        arrival = "Dotarłeś do celu.",
        routeStart = "Trasa: {d}, {t}.",
        minuteOne = "minuta",
        minuteMany = "minut",
        hourOne = "godzina",
        hourMany = "godziny",
        metreMany = "metrów",
        kmOne = "kilometr",
        kmMany = "kilometrów",
        decimalComma = true,
        testSentence = "Nawigacja głosowa włączona. Za 300 metrów skręć w lewo."
    )
)

private fun languageCode(language: String?): String =
    language?.trim()?.replace('_', '-')?.substringBefore('-')?.lowercase(Locale.ROOT).orEmpty()

private fun wordsFor(language: String?): SpeechWords =
    SPEECH_WORDS[languageCode(language)] ?: SPEECH_WORDS.getValue("en")

private fun isFrench(language: String?): Boolean = languageCode(language) == "fr"

/**
 * Spoken distance for [meters] in [language] (IETF tag, French by default):
 *  - below 1 km: rounded to the nearest 10 m under 200 m, to the nearest 50 m from 200 m
 *    ("40 mètres", "150 mètres", "300 mètres"); a value that rounds up to 1 km says "1 kilomètre";
 *  - from 1 km: rounded to the nearest half kilometre ("1 kilomètre", "1,5 kilomètre",
 *    "2 kilomètres", "4,5 kilomètres", "10 kilomètres").
 *
 * Negative values are treated as 0; non-finite values yield "". Unknown languages use English words.
 */
fun spokenDistance(meters: Double, language: String = "fr-FR"): String {
    if (!meters.isFinite()) return ""
    val words = wordsFor(language)
    val m = meters.coerceAtLeast(0.0)
    if (m < 1000.0) {
        val step = if (m >= 200.0) 50.0 else 10.0
        val rounded = ((m / step).roundToInt() * step).toInt()
        return if (rounded >= 1000) "1 ${words.kmOne}" else "$rounded ${words.metreMany}"
    }
    val halfKm = (m / 500.0).roundToLong()
    val whole = halfKm / 2L
    // French keeps the singular up to 1.5 ("1,5 kilomètre"); other languages go plural above 1 km.
    val plural = if (isFrench(language)) whole >= 2L else halfKm >= 3L
    val unit = if (plural) words.kmMany else words.kmOne
    return if (halfKm % 2L == 0L) {
        "$whole $unit"
    } else {
        val decimal = if (words.decimalComma) "," else "."
        "$whole${decimal}5 $unit"
    }
}

/** French spoken distance for [meters] — kept for callers/tests that want the French rules only. */
fun frenchDistance(meters: Double): String = spokenDistance(meters, "fr-FR")

/**
 * Full spoken sentence for a manoeuvre.
 *
 * With a finite [distanceMeters] the distance phrase of [language] is prefixed
 * ("Dans 150 mètres, …" / "In 150 meters, …"); with `null` the instruction is spoken on its own
 * (the "now" tier). The instruction text itself is never rewritten — Valhalla returns it in the
 * directions language and the TTS voice of the same language reads it. Returns "" for a blank
 * instruction or a non-finite distance.
 */
fun maneuverSentence(distanceMeters: Double?, instruction: String, language: String = "fr-FR"): String {
    val body = instruction.trim()
    if (body.isEmpty()) return ""
    if (distanceMeters == null) return body
    if (!distanceMeters.isFinite()) return ""
    val words = wordsFor(language)
    return words.prefix.replace("{d}", spokenDistance(distanceMeters, language)) + body
}

/** Spoken once when the destination is reached, in [language]. */
fun arrivalText(language: String = "fr-FR"): String = wordsFor(language).arrival

/**
 * Spoken route summary when guidance starts: the total distance and rounded duration, e.g.
 * "Itinéraire : 8,6 kilomètres, 10 minutes." / "Route: 8.6 kilometers, 10 minutes."
 * Returns "" when the distance is unusable (non-finite or not positive).
 */
fun routeStartSentence(distanceMeters: Double, durationSeconds: Double, language: String = "fr-FR"): String {
    if (!distanceMeters.isFinite() || distanceMeters <= 0.0) return ""
    val words = wordsFor(language)
    val distance = spokenDistance(distanceMeters, language)
    val totalMinutes = if (durationSeconds.isFinite() && durationSeconds > 0.0) {
        (durationSeconds / 60.0).roundToInt().coerceAtLeast(1)
    } else {
        0
    }
    if (totalMinutes <= 0) return ""
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val duration = when {
        hours <= 0 -> "$minutes ${if (minutes == 1) words.minuteOne else words.minuteMany}"
        minutes == 0 -> "$hours ${if (hours == 1) words.hourOne else words.hourMany}"
        else -> "$hours ${if (hours == 1) words.hourOne else words.hourMany} $minutes ${if (minutes == 1) words.minuteOne else words.minuteMany}"
    }
    return words.routeStart.replace("{d}", distance).replace("{t}", duration)
}

/** Sample sentence for the "Test voice" button in Settings, in [language]. */
fun testSentence(language: String = "fr-FR"): String = wordsFor(language).testSentence
