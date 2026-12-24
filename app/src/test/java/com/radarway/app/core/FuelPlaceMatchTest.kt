package com.radarway.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for [FuelPrices.looksLikeFuelPlace]: destination fuel-station detection by place name. */
class FuelPlaceMatchTest {

    @Test
    fun fuel_place_names_and_brands_match() {
        assertTrue(FuelPrices.looksLikeFuelPlace("Station service", "4 Quai Jean Moulin, Sens"))
        assertTrue(FuelPrices.looksLikeFuelPlace("Station d'essence", ""))
        assertTrue(FuelPrices.looksLikeFuelPlace("Station à essence", ""))
        assertTrue(FuelPrices.looksLikeFuelPlace("Fuel station", "89100 Sens"))
        assertTrue(FuelPrices.looksLikeFuelPlace("Gas station", ""))
        assertTrue(FuelPrices.looksLikeFuelPlace("Essence", ""))
        assertTrue(FuelPrices.looksLikeFuelPlace("TotalEnergies", "RN 6, Rosoy"))
        assertTrue(FuelPrices.looksLikeFuelPlace("Intermarché", "Station service, 14 rue X"))
        assertTrue(FuelPrices.looksLikeFuelPlace("Carrefour Contact", ""))
        // The display name alone is enough (index results carry the category label there).
        assertTrue(FuelPrices.looksLikeFuelPlace("Boutique", "Pompe à essence, Sens"))
        assertTrue(FuelPrices.looksLikeFuelPlace("Leclerc Drive", "Avenue de la Gare"))
    }

    @Test
    fun ordinary_places_do_not_match() {
        assertFalse(FuelPrices.looksLikeFuelPlace("Mairie de Sens", "Place de la République"))
        assertFalse(FuelPrices.looksLikeFuelPlace("Station de ski", "Saint-Lary-Soulan"))
        assertFalse(FuelPrices.looksLikeFuelPlace("Gare de Sens", ""))
        assertFalse(FuelPrices.looksLikeFuelPlace("Boulangerie", "12 rue du Commerce"))
        assertFalse(FuelPrices.looksLikeFuelPlace("Pharmacie du Parc", ""))
        assertFalse(FuelPrices.looksLikeFuelPlace("", ""))
    }
}
