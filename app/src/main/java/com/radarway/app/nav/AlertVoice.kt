package com.radarway.app.nav

import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import java.util.Locale

/** One spoken proximity-alert cue: [key] identifies it for de-duplication, [text] is what to say. */
data class AlertVoiceCue(val key: String, val text: String)

/**
 * Decides which proximity alerts to speak and when, in the language of the directions.
 *
 * Only [AlertCategory.CAMERA] and [AlertCategory.POLICE] alerts are spoken. For each alert two
 * tiers are produced once each as the distance shrinks:
 *  - `<= farMeters` (default 800 m) → `"$alertKey:far"` (early announcement);
 *  - `<= nearMeters` (default 300 m) → `"$alertKey:near"` (short reminder; also covers RED).
 *
 * Coalescing mirrors [VoiceAnnouncer]: a newly-appearing alert already inside [nearMeters] speaks
 * the near cue only (never far then near), and one already inside [farMeters] speaks far only.
 * An alert farther than [farMeters] is ignored and its keys are forgotten so entering far later
 * announces again; a state that disappears from a tick is forgotten too. [reset] forgets
 * everything.
 *
 * Pure, deterministic, no Android, no clock: unit-testable on the JVM.
 *
 * @param speedLimitAt returns the speed limit (km/h) shown with a speed-camera cue; by default
 *   the alert's own `speedLimitKmh` when positive. The root app can plug an OSM lookup here.
 */
class AlertVoiceAnnouncer(
    /** IETF language tag of the spoken guidance (same language as the directions). */
    @Volatile var language: String = "fr-FR",
    private val farMeters: Double = DEFAULT_FAR_METERS,
    private val nearMeters: Double = DEFAULT_NEAR_METERS,
    private val speedLimitAt: (ProximityState) -> Int? = { state ->
        state.alert.speedLimitKmh?.takeIf { it > 0 }
    }
) {
    /** Tiers already spoken per alert key. */
    private val spokenByKey = HashMap<String, MutableSet<String>>()

    /**
     * Call on every proximity evaluation tick with the current in-range alert states.
     * Returns the cues to speak right now, in [states] order (at most one cue per alert per tick).
     */
    fun onStates(states: List<ProximityState>): List<AlertVoiceCue> {
        val presentKeys = HashSet<String>(states.size * 2)
        val cues = ArrayList<AlertVoiceCue>()

        for (state in states) {
            if (!state.distanceMeters.isFinite()) continue
            val category = state.alert.category
            if (category != AlertCategory.CAMERA && category != AlertCategory.POLICE) continue

            val alertKey = state.alertKey
            if (state.distanceMeters > farMeters) {
                // Too far: forget both tiers so entering the far ring later announces again.
                spokenByKey.remove(alertKey)
                continue
            }
            presentKeys += alertKey
            val spoken = spokenByKey.getOrPut(alertKey) { HashSet() }

            if (state.distanceMeters <= nearMeters) {
                // The near cue supersedes far: mark far done so it is never spoken late
                // (a new alert first seen inside near speaks the near cue only).
                spoken.add(TIER_FAR)
                if (spoken.add(TIER_NEAR)) {
                    cues += AlertVoiceCue("$alertKey:$TIER_NEAR", nearCueText(state, category, language))
                }
            } else {
                if (spoken.add(TIER_FAR)) {
                    cues += AlertVoiceCue("$alertKey:$TIER_FAR", farCueText(state, category, language))
                }
            }
        }

        // Forget alerts that are no longer present in this tick.
        if (spokenByKey.isNotEmpty()) {
            val it = spokenByKey.keys.iterator()
            while (it.hasNext()) {
                if (it.next() !in presentKeys) it.remove()
            }
        }
        return cues
    }

    /** Forgets all de-duplication state (new route / nav stopped / alerts cleared). */
    fun reset() {
        spokenByKey.clear()
    }

    private fun farCueText(state: ProximityState, category: AlertCategory, language: String): String {
        val words = alertWordsFor(language)
        val distance = spokenDistance(state.distanceMeters, language)
        val inDistance = words.inDistance.replace("{d}", distance)
        return if (category == AlertCategory.CAMERA) {
            val limit = speedLimitAt(state)
            val limitClause = if (limit != null) words.limit.replace("{v}", limit.toString()) + " " else ""
            "${words.cameraFar} $limitClause$inDistance"
        } else {
            "${words.policeFar} $inDistance"
        }
    }

    private fun nearCueText(state: ProximityState, category: AlertCategory, language: String): String {
        val words = alertWordsFor(language)
        val distance = spokenDistance(state.distanceMeters, language)
        return if (category == AlertCategory.CAMERA) {
            val limit = speedLimitAt(state)
            val limitClause = if (limit != null) words.limit.replace("{v}", limit.toString()) + " " else ""
            limitClause + words.cameraNear.replace("{d}", distance)
        } else {
            words.policeNear.replace("{d}", distance)
        }
    }

    companion object {
        const val TIER_FAR = "far"
        const val TIER_NEAR = "near"

        /** Early announcement threshold (metres) — alerts are announced well before the camera. */
        const val DEFAULT_FAR_METERS = 800.0

        /** Short reminder threshold (metres). */
        const val DEFAULT_NEAR_METERS = 300.0
    }
}

/** Per-language alert phrases. `{d}` is a [spokenDistance] string, `{v}` a speed limit in km/h. */
private data class AlertWords(
    val cameraFar: String,
    val cameraNear: String,
    val policeFar: String,
    val policeNear: String,
    val inDistance: String,
    val limit: String,
    val rerouting: String,
    val recalculated: String,
    val offRoute: String
)

private val ALERT_WORDS: Map<String, AlertWords> = mapOf(
    "fr" to AlertWords(
        cameraFar = "Radar de vitesse.",
        cameraNear = "Radar dans {d}.",
        policeFar = "Police signalée.",
        policeNear = "Police dans {d}.",
        inDistance = "Dans {d}.",
        limit = "Vitesse limitée à {v} km/h.",
        rerouting = "Recalcul de l'itinéraire…",
        recalculated = "Itinéraire recalculé.",
        offRoute = "Vous êtes hors itinéraire."
    ),
    "en" to AlertWords(
        cameraFar = "Speed camera.",
        cameraNear = "Speed camera in {d}.",
        policeFar = "Police reported.",
        policeNear = "Police in {d}.",
        inDistance = "In {d}.",
        limit = "Speed limit {v} km/h.",
        rerouting = "Rerouting…",
        recalculated = "Route recalculated.",
        offRoute = "You are off route."
    ),
    "de" to AlertWords(
        cameraFar = "Blitzer.",
        cameraNear = "Blitzer in {d}.",
        policeFar = "Polizei gemeldet.",
        policeNear = "Polizei in {d}.",
        inDistance = "In {d}.",
        limit = "Tempolimit {v} km/h.",
        rerouting = "Route wird neu berechnet…",
        recalculated = "Route neu berechnet.",
        offRoute = "Sie sind von der Route abgewichen."
    ),
    "es" to AlertWords(
        cameraFar = "Radar de velocidad.",
        cameraNear = "Radar en {d}.",
        policeFar = "Policía reportada.",
        policeNear = "Policía en {d}.",
        inDistance = "En {d}.",
        limit = "Límite de velocidad {v} km/h.",
        rerouting = "Recalculando la ruta…",
        recalculated = "Ruta recalculada.",
        offRoute = "Ha salido de la ruta."
    ),
    "it" to AlertWords(
        cameraFar = "Autovelox.",
        cameraNear = "Autovelox tra {d}.",
        policeFar = "Polizia segnalata.",
        policeNear = "Polizia tra {d}.",
        inDistance = "Tra {d}.",
        limit = "Limite di velocità {v} km/h.",
        rerouting = "Ricalcolo del percorso…",
        recalculated = "Percorso ricalcolato.",
        offRoute = "Sei fuori percorso."
    ),
    "pt" to AlertWords(
        cameraFar = "Radar de velocidade.",
        cameraNear = "Radar em {d}.",
        policeFar = "Polícia reportada.",
        policeNear = "Polícia em {d}.",
        inDistance = "Em {d}.",
        limit = "Limite de velocidade {v} km/h.",
        rerouting = "A recalcular o itinerário…",
        recalculated = "Itinerário recalculado.",
        offRoute = "Está fora do itinerário."
    ),
    "nl" to AlertWords(
        cameraFar = "Snelheidscamera.",
        cameraNear = "Snelheidscamera over {d}.",
        policeFar = "Politie gemeld.",
        policeNear = "Politie over {d}.",
        inDistance = "Over {d}.",
        limit = "Snelheidslimiet {v} km/h.",
        rerouting = "Route wordt opnieuw berekend…",
        recalculated = "Route opnieuw berekend.",
        offRoute = "U bent van de route afgeweken."
    ),
    "pl" to AlertWords(
        cameraFar = "Fotoradar.",
        cameraNear = "Fotoradar za {d}.",
        policeFar = "Zgłoszono policję.",
        policeNear = "Policja za {d}.",
        inDistance = "Za {d}.",
        limit = "Ograniczenie prędkości {v} km/h.",
        rerouting = "Obliczanie trasy od nowa…",
        recalculated = "Trasa została przeliczona.",
        offRoute = "Zboczyłeś z trasy."
    )
)

private fun alertLanguageCode(language: String?): String =
    language?.trim()?.replace('_', '-')?.substringBefore('-')?.lowercase(Locale.ROOT).orEmpty()

private fun alertWordsFor(language: String?): AlertWords =
    ALERT_WORDS[alertLanguageCode(language)] ?: ALERT_WORDS.getValue("en")

/** Spoken when the driver leaves the route and the route is being recalculated, in [language]. */
fun reroutingText(language: String = "fr-FR"): String = alertWordsFor(language).rerouting

/** Spoken once the new route after an off-route detour is ready, in [language]. */
fun recalculatedText(language: String = "fr-FR"): String = alertWordsFor(language).recalculated

/** Spoken when the driver goes off route, in [language]. */
fun offRouteText(language: String = "fr-FR"): String = alertWordsFor(language).offRoute
