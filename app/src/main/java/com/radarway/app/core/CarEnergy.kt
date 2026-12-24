package com.radarway.app.core

/**
 * The car's energy, chosen in Settings › My Car. It decides which enabled fuel is the **primary**
 * one: the primary fuel is listed first in the pre-trip fuel popup and its price is the one shown
 * on the map labels when the station sells it (the other enabled fuels stay as secondary rows).
 *
 * [ELECTRIC] has no fuel of the official price feed, so the fuel popup and the map prices are
 * hidden for it; [HYBRID] uses the petrol E10 price as its primary fuel.
 */
enum class CarEnergy(val code: String, val label: String, val primaryFuel: FuelType?) {
    NOT_SET("", "Not set", null),
    DIESEL("diesel", "Diesel", FuelType.GAZOLE),
    PETROL_SP95("sp95", "Petrol SP95", FuelType.SP95),
    PETROL_SP98("sp98", "Petrol SP98", FuelType.SP98),
    PETROL_E10("e10", "Petrol E10", FuelType.E10),
    E85("e85", "E85", FuelType.E85),
    LPG("gplc", "LPG", FuelType.GPLC),
    HYBRID("hybrid", "Hybrid", FuelType.E10),
    ELECTRIC("electric", "Electric", null);

    /** False only for Electric: no fuel price applies. */
    val usesFuelPrices: Boolean get() = this != ELECTRIC

    companion object {
        /** Unknown, blank or null codes fall back to [NOT_SET]. */
        fun fromCode(raw: String?): CarEnergy {
            val cleaned = raw?.trim()?.lowercase().orEmpty()
            if (cleaned.isEmpty()) return NOT_SET
            return entries.firstOrNull { it.code == cleaned } ?: NOT_SET
        }

        /**
         * The enabled fuels in display order: the car's primary fuel first when it is enabled,
         * then the rest in enum declaration order. [NOT_SET], [ELECTRIC] (or a primary fuel that is
         * disabled) keep the plain enum order.
         */
        fun orderedFuels(enabledCodes: Set<String>, carEnergyCode: String?): List<FuelType> {
            val enabled = FuelType.enabled(enabledCodes)
            val primary = fromCode(carEnergyCode).primaryFuel ?: return enabled
            if (primary !in enabled) return enabled
            return listOf(primary) + enabled.filter { it != primary }
        }
    }
}
