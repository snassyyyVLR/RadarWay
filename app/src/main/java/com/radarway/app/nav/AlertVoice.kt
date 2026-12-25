package com.radarway.app.nav

import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import java.util.Locale

/** One spoken proximity-alert cue: [key] identifies it for de-duplication, [text] is what to say. */
data class AlertVoiceCue(val key: String, val text: String)

/**
 * Decides which proximity alerts to speak and when, in the language of the directions.
 *
 * Only [AlertCategory.CAMERA] and [AlertCategory.POLICE] alerts are spoken, and each alert is
 * announced **once**: the first tick it is inside the trigger distance (by default the YELLOW
 * proximity threshold, [DEFAULT_TRIGGER_METERS]; the app passes
 * `AppSettings.yellowDistanceMeters`). There is no second reminder.
 *
 * Coalescing: an alert farther than the trigger distance is forgotten, so re-entering the ring
 * later announces again; an alert that disappears from a tick is forgotten too; [reset] forgets
 * everything. A state that first appears already inside the ring is announced immediately.
 *
 * Pure, deterministic, no Android, no clock: unit-testable on the JVM.
 *
 * @param speedLimitAt returns the speed limit (km/h) shown with a speed-camera cue; by default
 *   the alert's own `speedLimitKmh` when positive. The root app can plug an OSM lookup here.
 */
class AlertVoiceAnnouncer(
    /** IETF language tag of the spoken guidance (same language as the directions). */
    @Volatile var language: String = "fr-FR",
    private val speedLimitAt: (ProximityState) -> Int? = { state ->
        state.alert.speedLimitKmh?.takeIf { it > 0 }
    }
) {
    /** Alert keys already announced while inside the trigger ring. */
    private val spokenKeys = HashSet<String>()

    /**
     * Call on every proximity evaluation tick with the current in-range alert states.
     *
     * @param triggerMeters distance at which an alert is announced (the YELLOW threshold).
     * @return cues to speak right now, in [states] order (at most one cue per alert ever, until
     *   the alert leaves the trigger ring / disappears / [reset] is called).
     */
    fun onStates(states: List<ProximityState>, triggerMeters: Double = DEFAULT_TRIGGER_METERS): List<AlertVoiceCue> {
        val limit = if (triggerMeters.isFinite() && triggerMeters > 0.0) triggerMeters else DEFAULT_TRIGGER_METERS
        val presentKeys = HashSet<String>(states.size * 2)
        val cues = ArrayList<AlertVoiceCue>()

        for (state in states) {
            if (!state.distanceMeters.isFinite()) continue
            val category = state.alert.category
            if (category != AlertCategory.CAMERA && category != AlertCategory.POLICE) continue

            val alertKey = state.alertKey
            if (state.distanceMeters > limit) {
                // Outside the trigger ring: forget it so entering the ring later announces again.
                spokenKeys.remove(alertKey)
                continue
            }
            presentKeys += alertKey
            if (spokenKeys.add(alertKey)) {
                cues += AlertVoiceCue(alertKey, cueText(state, category, language))
            }
        }

        // Forget alerts that are no longer present in this tick.
        if (spokenKeys.isNotEmpty()) spokenKeys.retainAll(presentKeys)
        return cues
    }

    /** Forgets all de-duplication state (new route / nav stopped / alerts cleared). */
    fun reset() {
        spokenKeys.clear()
    }

    private fun cueText(state: ProximityState, category: AlertCategory, language: String): String {
        val words = alertWordsFor(language)
        val distance = spokenDistance(state.distanceMeters, language)
        // Legal edition: the generic "Zone de contrôle" announcement — no camera type, no limit.
        if (state.alert.type == com.radarway.app.core.AlertType.ZONE_CONTROL) {
            return words.zoneCue.replace("{d}", distance)
        }
        return if (category == AlertCategory.CAMERA) {
            val sentence = words.cameraCue.replace("{d}", distance)
            val limit = speedLimitAt(state)
            if (limit != null) "$sentence ${words.limit.replace("{v}", limit.toString())}" else sentence
        } else {
            words.policeCue.replace("{d}", distance)
        }
    }

    companion object {
        /** Default trigger distance (metres): the default YELLOW proximity threshold. */
        const val DEFAULT_TRIGGER_METERS = 1000.0
    }
}

/** Per-language alert phrases. `{d}` is a [spokenDistance] string, `{v}` a speed limit in km/h. */
private data class AlertWords(
    val cameraCue: String,
    val policeCue: String,
    val limit: String,
    val rerouting: String,
    val recalculated: String,
    val offRoute: String,
    /** Legal edition: the one generic zone announcement. */
    val zoneCue: String
)

private val ALERT_WORDS: Map<String, AlertWords> = mapOf(
    "fr" to AlertWords(
        cameraCue = "Radar dans {d}.",
        policeCue = "Police dans {d}.",
        limit = "Vitesse limitée à {v} km/h.",
        rerouting = "Recalcul de l'itinéraire…",
        recalculated = "Itinéraire recalculé.",
        offRoute = "Vous êtes hors itinéraire.",
        zoneCue = "Zone de contrôle dans {d}."
    ),
    "en" to AlertWords(
        cameraCue = "Speed camera in {d}.",
        policeCue = "Police in {d}.",
        limit = "Speed limit {v} km/h.",
        rerouting = "Rerouting…",
        recalculated = "Route recalculated.",
        offRoute = "You are off route.",
        zoneCue = "Speed control zone in {d}."
    ),
    "de" to AlertWords(
        cameraCue = "Blitzer in {d}.",
        policeCue = "Polizei in {d}.",
        limit = "Tempolimit {v} km/h.",
        rerouting = "Route wird neu berechnet…",
        recalculated = "Route neu berechnet.",
        offRoute = "Sie sind von der Route abgewichen.",
        zoneCue = "Kontrollzone in {d}."
    ),
    "es" to AlertWords(
        cameraCue = "Radar en {d}.",
        policeCue = "Policía en {d}.",
        limit = "Límite de velocidad {v} km/h.",
        rerouting = "Recalculando la ruta…",
        recalculated = "Ruta recalculada.",
        offRoute = "Ha salido de la ruta.",
        zoneCue = "Zona de control en {d}."
    ),
    "it" to AlertWords(
        cameraCue = "Autovelox tra {d}.",
        policeCue = "Polizia tra {d}.",
        limit = "Limite di velocità {v} km/h.",
        rerouting = "Ricalcolo del percorso…",
        recalculated = "Percorso ricalcolato.",
        offRoute = "Sei fuori percorso.",
        zoneCue = "Zona di controllo tra {d}."
    ),
    "pt" to AlertWords(
        cameraCue = "Radar em {d}.",
        policeCue = "Polícia em {d}.",
        limit = "Limite de velocidade {v} km/h.",
        rerouting = "A recalcular o itinerário…",
        recalculated = "Itinerário recalculado.",
        offRoute = "Está fora do itinerário.",
        zoneCue = "Zona de controlo em {d}."
    ),
    "nl" to AlertWords(
        cameraCue = "Snelheidscamera over {d}.",
        policeCue = "Politie over {d}.",
        limit = "Snelheidslimiet {v} km/h.",
        rerouting = "Route wordt opnieuw berekend…",
        recalculated = "Route opnieuw berekend.",
        offRoute = "U bent van de route afgeweken.",
        zoneCue = "Controlezone over {d}."
    ),
    "pl" to AlertWords(
        cameraCue = "Fotoradar za {d}.",
        policeCue = "Policja za {d}.",
        limit = "Ograniczenie prędkości {v} km/h.",
        rerouting = "Obliczanie trasy od nowa…",
        recalculated = "Trasa została przeliczona.",
        offRoute = "Zboczyłeś z trasy.",
        zoneCue = "Strefa kontroli za {d}."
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
