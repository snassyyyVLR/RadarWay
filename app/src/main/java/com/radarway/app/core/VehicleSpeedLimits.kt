package com.radarway.app.core

/**
 * Statutory maximum speeds of the vehicle class itself (French Code de la route), applied on top
 * of the posted limit of the road: a truck or a bus is bound by the sign AND by its own class
 * limit, so the effective limit is the lower of the two. Car and van (≤ 3.5 t) follow the posted
 * limit only.
 *
 *  - Truck > 3.5 t (art. R413-8): 90 km/h on motorways, 90 km/h up to 12 t on trunk / express
 *    roads (80 km/h above 12 t), 80 km/h on the other roads, 50 km/h in built-up areas.
 *  - Bus (art. R413-10): 100 km/h on motorways and dual carriageways up to 10 t (90 km/h above),
 *    90 km/h on the other roads outside built-up areas, 50 km/h in built-up areas.
 */
object VehicleSpeedLimits {
    const val URBAN_KMH: Int = 50
    const val TRUCK_MOTORWAY_KMH: Int = 90
    /** Truck weight up to which a dual carriageway allows 90 km/h (R413-8 2°). */
    const val TRUCK_DUAL_MAX_T: Double = 12.0
    const val TRUCK_DUAL_KMH: Int = 90
    const val TRUCK_ROAD_KMH: Int = 80

    /** Bus weight up to which motorways and dual carriageways allow 100 km/h (R413-10 II). */
    const val BUS_100_MAX_T: Double = 10.0
    const val BUS_FAST_KMH: Int = 100
    const val BUS_HEAVY_FAST_KMH: Int = 90
    const val BUS_ROAD_KMH: Int = 90

    /**
     * Speed ceiling (km/h) of [profile] on a road of OSM class [highway], or null when the
     * vehicle has no class limit of its own (car, van) and only the posted limit applies.
     */
    fun capKmh(profile: VehicleProfile, highway: String?, builtUp: Boolean): Int? {
        val cls = highway?.trim()?.lowercase().orEmpty()
        val motorway = cls == "motorway" || cls == "motorway_link"
        val dual = cls == "trunk" || cls == "trunk_link"
        return when (profile.type) {
            VehicleType.CAR, VehicleType.VAN -> null
            VehicleType.TRUCK -> when {
                builtUp -> URBAN_KMH
                motorway -> TRUCK_MOTORWAY_KMH
                dual -> if (profile.weightT <= TRUCK_DUAL_MAX_T) TRUCK_DUAL_KMH else TRUCK_ROAD_KMH
                else -> TRUCK_ROAD_KMH
            }
            VehicleType.BUS -> when {
                builtUp -> URBAN_KMH
                motorway || dual -> if (profile.weightT <= BUS_100_MAX_T) BUS_FAST_KMH else BUS_HEAVY_FAST_KMH
                else -> BUS_ROAD_KMH
            }
        }
    }
}
