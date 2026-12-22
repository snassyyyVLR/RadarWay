package com.radarway.app.nav

import java.text.Normalizer
import java.util.Locale

/**
 * Text normalisation shared by the French intent router, the local POI index and the legacy
 * category matcher: accent / case folding, filler-word stripping, "near <place>" splitting and
 * LIKE escaping. Pure Kotlin (no Android), unit-testable on the JVM.
 *
 * Convention: every function except [fold] works on an already [normalize]d string, i.e. lowercase
 * ASCII words separated by single spaces (`"pharmacie pres de sens"`).
 */
object SearchText {

    private val MARKS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val MULTI_SPACE = Regex(" +")

    private val LIGATURES = mapOf('œ' to "oe", 'æ' to "ae", 'ß' to "ss")

    /** Folds case and accents: NFD + strip combining marks, ligatures expanded, lowercase. Keeps punctuation. */
    fun fold(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(nfd.length)
        for (ch in nfd) {
            val rep = LIGATURES[ch.lowercaseChar()]
            if (rep != null) sb.append(rep) else sb.append(ch)
        }
        return sb.toString().replace(MARKS, "").lowercase(Locale.ROOT)
    }

    /** [fold] then everything non-alphanumeric becomes a single space, trimmed. */
    fun normalize(input: String): String =
        fold(input).replace(NON_ALNUM, " ").trim().replace(MULTI_SPACE, " ")

    /** Escapes `%`, `_` and `\` for `LIKE ? ESCAPE '\'`. */
    fun likeTerm(normalized: String): String =
        normalized.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** Whole-word sequences (normalized) that mean "around me" and carry no place name. */
    private val PROXIMITY_FILLERS = listOf(
        "les plus proches", "au plus proche", "le plus proche", "a cote de moi", "proche de moi",
        "pres de moi", "autour de moi", "a proximite", "dans le coin", "around me", "near me",
        "a cote", "du coin", "closest", "nearby"
    )

    /** Leading politeness phrases dropped only when something remains after them. */
    private val LEADING_FILLERS = listOf("je cherche", "trouve moi", "ou est", "trouver")

    /** Leading articles / prepositions dropped only when something remains after them. */
    private val LEADING_PARTICLES = listOf("un", "une", "des", "les", "le", "la", "de", "du", "d", "l")

    /**
     * "near <place>" separators, longest first. Everything after the FIRST separator is the place
     * hint (`"pharmacie pres de sens"` -> body `"pharmacie"`, hint `"sens"`).
     */
    private val LOCATION_HINTS = listOf(
        "a cote de", "du cote de", "vers le", "pres de", "pres du", "pres d", "vers", "near"
    )

    /**
     * Removes the proximity fillers ("à proximité", "près de moi", "autour de moi"…) and — only
     * when something remains — leading politeness phrases and articles ("je cherche une", "le"…).
     * The result is normalized again (single spaces, trimmed).
     */
    fun stripFillers(normalized: String): String {
        var text = collapse(normalized)
        // Proximity fillers can appear anywhere ("station service a proximite").
        for (phrase in PROXIMITY_FILLERS) {
            text = collapse(removeSequence(text, phrase))
        }
        // Leading politeness / articles, repeatedly, as long as a usable remainder stays.
        var changed = true
        while (changed) {
            changed = false
            for (phrase in LEADING_FILLERS + LEADING_PARTICLES) {
                val stripped = collapse(removeLeadingSequence(text, phrase))
                if (stripped.isNotEmpty() && stripped != text) {
                    text = stripped
                    changed = true
                }
            }
        }
        return collapse(text)
    }

    /**
     * Splits a normalized query at the first "near <place>" separator. Returns the text before it
     * (normalized) and the place hint after it, or `hint = null`. A separator with nothing before
     * or after it is ignored (no split).
     */
    fun splitLocationHint(normalized: String): Pair<String, String?> {
        val text = collapse(normalized)
        var bestIndex = -1
        var bestPhrase = ""
        for (phrase in LOCATION_HINTS) {
            val idx = indexOfSequence(text, phrase)
            if (idx >= 0 && (bestIndex < 0 || idx < bestIndex)) {
                bestIndex = idx
                bestPhrase = phrase
            }
        }
        if (bestIndex < 0) return text to null
        val body = collapse(text.substring(0, bestIndex))
        val hint = collapse(text.substring(bestIndex + bestPhrase.length))
        if (body.isEmpty() || hint.isEmpty()) return text to null
        return body to hint
    }

    /** True when [phrase] (a normalized sequence of whole words) occurs in [text]. */
    fun containsSequence(text: String, phrase: String): Boolean = indexOfSequence(text, phrase) >= 0

    /** Removes every whole-word occurrence of [phrase] from [text]; the rest is collapsed. */
    fun removeSequence(text: String, phrase: String): String {
        if (phrase.isEmpty()) return text
        var out = text
        while (true) {
            val idx = indexOfSequence(out, phrase)
            if (idx < 0) break
            out = out.substring(0, idx) + " " + out.substring(idx + phrase.length)
        }
        return collapse(out)
    }

    /** Removes [phrase] when it is the leading whole-word sequence of [text]. */
    fun removeLeadingSequence(text: String, phrase: String): String {
        if (phrase.isEmpty()) return text
        val t = collapse(text)
        if (t == phrase) return ""
        if (t.startsWith("$phrase ")) return collapse(t.substring(phrase.length))
        return t
    }

    /** Normalized word list of [text]. */
    fun tokens(text: String): List<String> = collapse(text).split(' ').filter { it.isNotEmpty() }

    private fun collapse(text: String): String = text.trim().replace(MULTI_SPACE, " ")

    /**
     * Index of the first whole-word occurrence of [phrase] in [text] (index in the collapsed,
     * un-padded text), or -1. Padding with one space on both sides makes the word boundaries
     * simple; the leading pad is consumed by the match, so the padded index equals the text index.
     */
    private fun indexOfSequence(text: String, phrase: String): Int {
        val t = collapse(text)
        val p = collapse(phrase)
        if (p.isEmpty()) return -1
        return " $t ".indexOf(" $p ")
    }
}
