package com.radarway.app.nav

/**
 * What a free-text place-search query means (design: docs/search-architecture.md §4.4).
 *
 * - [TooShort]: nothing usable to search for (fewer than 2 normalized characters).
 * - [Named]: a name/brand/address query, left to free-text search (Photon + local brand/name index).
 * - [Category]: a POI category query. [categoryIds] lists the winning category (longest-term
 *   category first, usually one id); [nameFilter] holds the residual tokens folded to lowercase
 *   (`"marie"` in "boulangerie Marie", null when none); [locationHint] is the normalized place
 *   after "près de / à côté de / vers" (`"sens"` in "pharmacie près de Sens", null when none);
 *   [pure] is true when there are no residual tokens (the query was just the category term).
 */
sealed interface SearchIntent {
    data object TooShort : SearchIntent
    data class Named(val text: String) : SearchIntent
    data class Category(
        val categoryIds: List<String>,
        val nameFilter: String?,
        val locationHint: String?,
        val pure: Boolean,
    ) : SearchIntent
}

/**
 * Intent router for the place search: normalizes the raw query, splits a trailing "near <place>"
 * hint, strips request fillers, then resolves the longest whole-word synonym via [FrenchSynonyms].
 * Pure Kotlin, JVM-testable.
 */
object IntentRouter {

    /**
     * Routes [raw] to a [SearchIntent]:
     * 1. [SearchText.normalize]; `< 2` characters -> [SearchIntent.TooShort].
     * 2. [SearchText.splitLocationHint] separates the place hint ("près de Sens", "vers Paris"…).
     * 3. [SearchText.stripFillers] drops proximity fillers ("à proximité", "près de moi") and
     *    leading politeness/articles ("je cherche une").
     * 4. [FrenchSynonyms.matchLongest] picks the longest whole-word term; guards handled there.
     *    No match -> [SearchIntent.Named] with the trimmed raw query.
     * 5. The matched term is removed from the query; the residual tokens (fillers stripped again)
     *    become the folded `nameFilter` of [SearchIntent.Category].
     */
    fun route(raw: String): SearchIntent {
        val norm = SearchText.normalize(raw)
        if (norm.length < 2) return SearchIntent.TooShort
        val (body, hint) = SearchText.splitLocationHint(norm)
        val stripped = SearchText.stripFillers(body)
        val hit = FrenchSynonyms.matchLongest(stripped)
            ?: return SearchIntent.Named(raw.trim())
        val remaining = SearchText.removeSequence(stripped, hit.matchedTerm)
        val residual = SearchText.stripFillers(remaining).trim()
        return SearchIntent.Category(
            categoryIds = listOf(hit.category.id),
            nameFilter = residual.ifEmpty { null },
            locationHint = hint,
            pure = residual.isEmpty(),
        )
    }
}
