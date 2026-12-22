package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [SearchText]. */
class SearchTextTest {

    @Test
    fun fold_stripsAccentsCaseAndExpandsLigatures() {
        assertEquals("pharmacie d evreux", SearchText.normalize("Pharmacie d'Évreux"))
        assertEquals("coeur", SearchText.fold("Cœur"))
        assertEquals("coeur", SearchText.normalize("cœur"))
        assertEquals("oeuf", SearchText.fold("Œuf"))
        assertEquals("station service", SearchText.normalize("Station-Service"))
        assertEquals("hopital", SearchText.normalize("Hôpital"))
        assertEquals("degre 30", SearchText.normalize("  Degré 30°  "))
    }

    @Test
    fun normalize_collapsesPunctuationAndSpaces() {
        assertEquals("totalenergies", SearchText.normalize("  TotalEnergies  "))
        assertEquals("total energies", SearchText.normalize("total / energies"))
        assertEquals("a6 aire", SearchText.normalize("A6, aire !!"))
        assertEquals("", SearchText.normalize("   "))
    }

    @Test
    fun likeTerm_escapesWildcards() {
        assertEquals("100\\%\\_x", SearchText.likeTerm("100%_x"))
        assertEquals("a\\\\b", SearchText.likeTerm("a\\b"))
        assertEquals("station service", SearchText.likeTerm("station service"))
    }

    @Test
    fun stripFillers_removesProximityAndLeadingFillers() {
        assertEquals("station service", SearchText.stripFillers(SearchText.normalize("station service à proximité")))
        assertEquals("pharmacie", SearchText.stripFillers(SearchText.normalize("près de moi pharmacie")))
        assertEquals("boulangerie", SearchText.stripFillers(SearchText.normalize("je cherche une boulangerie")))
        assertEquals("tabac", SearchText.stripFillers(SearchText.normalize("le tabac")))
        assertEquals("pharmacie du centre", SearchText.stripFillers(SearchText.normalize("pharmacie du centre")))
    }

    @Test
    fun stripFillers_neverEmptiesAQueryMadeOnlyOfFillers() {
        // Nothing usable remains after the article: the original stays rather than becoming "".
        assertEquals("les", SearchText.stripFillers("les"))
        assertEquals("le", SearchText.stripFillers("le"))
    }

    @Test
    fun splitLocationHint_splitsAtNearPhrases() {
        val (body1, hint1) = SearchText.splitLocationHint(SearchText.normalize("pharmacie près de Sens"))
        assertEquals("pharmacie", body1)
        assertEquals("sens", hint1)

        val (body2, hint2) = SearchText.splitLocationHint(SearchText.normalize("pharmacie pres d'Auxerre"))
        assertEquals("pharmacie", body2)
        assertEquals("auxerre", hint2)

        val (body3, hint3) = SearchText.splitLocationHint(SearchText.normalize("boulangerie Marie"))
        assertEquals("boulangerie marie", body3)
        assertNull(hint3)

        val (body4, hint4) = SearchText.splitLocationHint(SearchText.normalize("pharmacie vers Paris"))
        assertEquals("pharmacie", body4)
        assertEquals("paris", hint4)
    }

    @Test
    fun splitLocationHint_ignoresSeparatorWithoutBodyOrHint() {
        val (body, hint) = SearchText.splitLocationHint(SearchText.normalize("près de Sens"))
        assertNull(hint)
        assertEquals("pres de sens", body)

        val (body2, hint2) = SearchText.splitLocationHint(SearchText.normalize("pharmacie près de"))
        assertNull(hint2)
        assertEquals("pharmacie pres de", body2)
    }

    @Test
    fun containsSequence_isWholeWordOnly() {
        assertTrue(SearchText.containsSequence("bar tabac", "bar"))
        assertTrue(SearchText.containsSequence("bar tabac", "bar tabac"))
        assertFalse(SearchText.containsSequence("barbecue", "bar"))
        assertFalse(SearchText.containsSequence("tabaco", "tabac"))
    }

    @Test
    fun removeSequence_removesWholeWordOccurrencesOnly() {
        assertEquals("station", SearchText.removeSequence("station service", "service"))
        assertEquals("barbecue", SearchText.removeSequence("barbecue", "bar"))
        assertEquals("marie", SearchText.removeSequence("boulangerie marie", "boulangerie"))
    }

    @Test
    fun removeLeadingSequence_firstWordOnly() {
        assertEquals("tabac", SearchText.removeLeadingSequence("la tabac", "la"))
        assertEquals("", SearchText.removeLeadingSequence("la", "la"))
        assertEquals("table", SearchText.removeLeadingSequence("table", "ta"))
    }

    @Test
    fun tokens_splitsOnSpaces() {
        assertEquals(listOf("station", "service"), SearchText.tokens("  station   service "))
        assertEquals(emptyList<String>(), SearchText.tokens("   "))
    }
}
