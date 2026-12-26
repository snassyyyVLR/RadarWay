package com.radarway.app.core

import org.json.JSONObject

/**
 * OSM `opening_hours` of a POI, read from the POI index `tags` JSON and rendered for people
 * instead of machines: weekday codes in the UI language and `24/7`.
 */
object OpeningHours {
    /**
     * Raw `opening_hours` value of a POI index `tags` JSON object (`{"opening_hours":"Mo-Fr 8:00-18:00"}`),
     * or null when the JSON is missing/corrupt or the tag is absent/blank.
     */
    fun fromTags(tagsJson: String?): String? {
        if (tagsJson.isNullOrBlank()) return null
        return try {
            val value = JSONObject(tagsJson).optString("opening_hours", "").trim()
            value.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    private val DAY_CODES = mapOf(
        "Mo" to "Lu", "Tu" to "Ma", "We" to "Me", "Th" to "Je",
        "Fr" to "Ve", "Sa" to "Sa", "Su" to "Di"
    )

    private val FRENCH_WORDS = mapOf("off" to "fermé", "closed" to "fermé")

    /**
     * Human form of an OSM `opening_hours` value: `24/7` becomes `24h/24` (French) / `24/7`, and
     * weekday codes become `Lu…Di` when [french]. Other specs (times, months, "PH", comments) are
     * kept as written. Null for blank input.
     */
    fun format(raw: String?, french: Boolean): String? {
        val text = raw?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        if (text.isEmpty()) return null
        if (text == "24/7") return if (french) "24h/24" else "24/7"
        if (!french) return text
        val sb = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch.isLetter() && (i == 0 || !text[i - 1].isLetterOrDigit())) {
                var wordEnd = i
                while (wordEnd < text.length && text[wordEnd].isLetter()) wordEnd++
                val word = text.substring(i, wordEnd)
                val rep = when (word) {
                    in DAY_CODES -> DAY_CODES[word]
                    else -> FRENCH_WORDS[word.lowercase()]
                }
                if (rep != null) {
                    sb.append(rep)
                    i = wordEnd
                    continue
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }
}
