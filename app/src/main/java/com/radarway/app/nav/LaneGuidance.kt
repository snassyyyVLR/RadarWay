package com.radarway.app.nav

import org.json.JSONArray
import org.json.JSONObject

/** Direction of one lane, mapped from Valhalla's `intersections[].lanes[].directions` strings. */
enum class LaneDirection {
    LEFT, SLIGHT_LEFT, STRAIGHT, SLIGHT_RIGHT, RIGHT, SHARP_LEFT, SHARP_RIGHT, U_TURN, REVERSE, MERGE, UNKNOWN
}

/** One lane of a Valhalla intersection. */
data class LaneInfo(
    val directions: List<LaneDirection>,
    val valid: Boolean,
    val active: Boolean
) {
    val isStraight: Boolean get() = directions.any { it == LaneDirection.STRAIGHT }
}

/**
 * Lane and exit-sign information for one manoeuvre, extracted from the first Valhalla
 * `intersections[]` entry that carries lanes or a sign.
 */
data class LaneGuidance(
    val lanes: List<LaneInfo> = emptyList(),
    val exitNumber: String? = null,
    val toward: List<String> = emptyList(),
    val signNames: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = lanes.isEmpty() && exitNumber == null && toward.isEmpty() && signNames.isEmpty()

    /** Lanes worth drawing: `valid == true` lanes; when none is valid, all lanes. */
    val displayLanes: List<LaneInfo> get() = lanes.filter { it.valid }.ifEmpty { lanes }
}

/** Parses Valhalla manoeuvre JSON into [LaneGuidance]; pure JVM, never throws on garbage. */
object LaneGuidanceParser {

    private val WHITESPACE = Regex("\\s+")

    /** Case-insensitive mapping of a Valhalla lane direction string to [LaneDirection]. */
    fun parseDirection(raw: String): LaneDirection {
        val normalized = WHITESPACE.replace(
            raw.trim().lowercase().replace('_', ' ').replace('-', ' '),
            " "
        )
        return when (normalized) {
            "left" -> LaneDirection.LEFT
            "slight left" -> LaneDirection.SLIGHT_LEFT
            "straight" -> LaneDirection.STRAIGHT
            "slight right" -> LaneDirection.SLIGHT_RIGHT
            "right" -> LaneDirection.RIGHT
            "sharp left" -> LaneDirection.SHARP_LEFT
            "sharp right" -> LaneDirection.SHARP_RIGHT
            "uturn", "u turn" -> LaneDirection.U_TURN
            "reverse" -> LaneDirection.REVERSE
            "merge" -> LaneDirection.MERGE
            else -> LaneDirection.UNKNOWN
        }
    }

    /**
     * Builds the guidance for one manoeuvre: lanes + sign from its FIRST intersection that has
     * lanes or a sign (fallback: first intersection).
     */
    fun forManeuver(maneuver: JSONObject): LaneGuidance {
        val intersections = maneuver.optJSONArray("intersections") ?: return LaneGuidance()
        if (intersections.length() == 0) return LaneGuidance()

        var chosen: JSONObject? = null
        for (i in 0 until intersections.length()) {
            val intersection = intersections.optJSONObject(i) ?: continue
            val lanes = intersection.optJSONArray("lanes")
            val sign = intersection.optJSONObject("sign")
            if (lanes != null && lanes.length() > 0) {
                chosen = intersection
                break
            }
            if (sign != null && sign.length() > 0) {
                chosen = intersection
                break
            }
        }
        if (chosen == null) {
            for (i in 0 until intersections.length()) {
                val intersection = intersections.optJSONObject(i)
                if (intersection != null) {
                    chosen = intersection
                    break
                }
            }
        }
        val intersection = chosen ?: return LaneGuidance()

        val lanes = parseLanes(intersection.optJSONArray("lanes"))
        val sign = intersection.optJSONObject("sign") ?: return LaneGuidance(lanes = lanes)

        val exitNumber = readStrings(sign.opt("exit_number")).firstOrNull()
        val towardRaw = readStrings(sign.opt("exit_toward")).distinct()
        val branchNames = ArrayList<String>()
        val branchKeys = sign.keys().asSequence()
            .filter { it == "exit_branch" || it.startsWith("exit_branch_") || it == "exit_name" || it == "exit_names" }
            .sorted()
            .toList()
        for (key in branchKeys) branchNames += readStrings(sign.opt(key))
        val signNames = branchNames.distinct()
        val toward = towardRaw.ifEmpty { signNames }
        return LaneGuidance(lanes = lanes, exitNumber = exitNumber, toward = toward, signNames = signNames)
    }

    /** Short human text for the sign, e.g. "Sortie 12 · Paris" / "Vers Paris" — or null. */
    fun signText(guidance: LaneGuidance, language: String = "fr-FR"): String? {
        val french = language.trim().lowercase().startsWith("fr")
        val targets = guidance.toward.ifEmpty { guidance.signNames }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val number = guidance.exitNumber?.trim()?.takeIf { it.isNotEmpty() }
        val joined = targets.joinToString(", ")
        return when {
            number != null && targets.isNotEmpty() ->
                if (french) "Sortie $number · $joined" else "Exit $number · $joined"
            number != null -> if (french) "Sortie $number" else "Exit $number"
            targets.isNotEmpty() -> if (french) "Vers $joined" else "Toward $joined"
            else -> null
        }
    }

    private fun parseLanes(array: JSONArray?): List<LaneInfo> {
        if (array == null) return emptyList()
        val lanes = ArrayList<LaneInfo>()
        for (i in 0 until array.length()) {
            val lane = array.optJSONObject(i) ?: continue
            val directions = ArrayList<LaneDirection>()
            val rawDirections = lane.optJSONArray("directions")
            if (rawDirections != null) {
                for (j in 0 until rawDirections.length()) {
                    val raw = rawDirections.opt(j)
                    if (raw is String) directions += parseDirection(raw)
                }
            }
            lanes += LaneInfo(
                directions = directions,
                valid = lane.optBoolean("valid", false),
                active = lane.optBoolean("active", false)
            )
        }
        return lanes
    }

    /** Reads a JSON string array (or a single string / number) into trimmed non-blank strings. */
    private fun readStrings(value: Any?): List<String> {
        val out = ArrayList<String>()
        fun add(item: Any?) {
            when (item) {
                is String -> item.trim().takeIf { it.isNotEmpty() }?.let { out += it }
                is Number -> out += item.toString()
            }
        }
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) add(value.opt(i))
            else -> add(value)
        }
        return out
    }
}
