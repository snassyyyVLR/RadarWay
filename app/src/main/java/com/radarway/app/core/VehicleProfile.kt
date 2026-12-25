package com.radarway.app.core

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Vehicle type selected in Settings › Vehicle. Car routes with Valhalla's `auto` costing; Van and
 * Truck use the `truck` costing with real height / width / length / weight / axle limits (and
 * hazmat restrictions); Bus uses the `bus` costing (bus access on the roads).
 */
enum class VehicleType(val code: String, val label: String) {
    CAR("car", "Car"),
    VAN("van", "Van"),
    TRUCK("truck", "Truck"),
    BUS("bus", "Bus");

    companion object {
        /** Unknown, blank or null codes fall back to [CAR]. */
        fun fromCode(raw: String?): VehicleType =
            entries.firstOrNull { it.code == raw?.trim()?.lowercase() } ?: CAR
    }
}

/**
 * Routing profile of the vehicle: the Valhalla costing model ([costing]) and, for the truck
 * costing, the dimensions that make the router respect bridge heights and weight limits on the
 * way ([usesTruckDimensions]). Values are always clamped to the editable bounds by [clamped].
 */
data class VehicleProfile(
    val type: VehicleType = VehicleType.CAR,
    /** Total height in metres (trailer included). */
    val heightM: Double = 4.0,
    val widthM: Double = 2.55,
    /** Total length in metres. */
    val lengthM: Double = 12.0,
    /** Maximum gross weight in metric tons. */
    val weightT: Double = 19.0,
    /** Maximum axle load in metric tons. */
    val axleLoadT: Double = 11.5,
    val axleCount: Int = 5,
    val hazmat: Boolean = false
) {
    /** True for every type but a car: the route uses a heavy-vehicle costing model. */
    val isHeavy: Boolean get() = type != VehicleType.CAR

    /** Valhalla costing model name: car → `auto`, van/truck → `truck`, bus → `bus`. */
    val costing: String
        get() = when (type) {
            VehicleType.CAR -> "auto"
            VehicleType.VAN, VehicleType.TRUCK -> "truck"
            VehicleType.BUS -> "bus"
        }

    /**
     * True when the dimension options are sent with the request. Only the truck costing takes
     * height / width / length / weight / axle load / hazmat; the bus costing has none of them.
     */
    val usesTruckDimensions: Boolean
        get() = type == VehicleType.VAN || type == VehicleType.TRUCK

    /** Bounds-checked copy of this profile. */
    fun clamped(): VehicleProfile = copy(
        heightM = heightM.coerceIn(MIN_HEIGHT_M, MAX_HEIGHT_M),
        widthM = widthM.coerceIn(MIN_WIDTH_M, MAX_WIDTH_M),
        lengthM = lengthM.coerceIn(MIN_LENGTH_M, MAX_LENGTH_M),
        weightT = weightT.coerceIn(MIN_WEIGHT_T, MAX_WEIGHT_T),
        axleLoadT = axleLoadT.coerceIn(MIN_AXLE_LOAD_T, MAX_AXLE_LOAD_T),
        axleCount = axleCount.coerceIn(MIN_AXLE_COUNT, MAX_AXLE_COUNT)
    )

    /**
     * Short vehicle line for the route screen, e.g. `Truck 4.0 m · 19.0 t` (plus `· hazmat`), or
     * `Bus`. Null for a car.
     */
    fun summaryLabel(): String? = when (type) {
        VehicleType.CAR -> null
        VehicleType.BUS -> type.label
        VehicleType.VAN, VehicleType.TRUCK -> buildString {
            append(type.label)
            append(" ")
            append(String.format(Locale.ROOT, "%.1f m", heightM))
            append(" · ")
            append(String.format(Locale.ROOT, "%.1f t", weightT))
            if (hazmat) append(" · hazmat")
        }
    }

    companion object {
        const val MIN_HEIGHT_M: Double = 1.5
        const val MAX_HEIGHT_M: Double = 5.0
        const val HEIGHT_STEP_M: Double = 0.1
        const val MIN_WIDTH_M: Double = 1.6
        const val MAX_WIDTH_M: Double = 3.0
        const val WIDTH_STEP_M: Double = 0.05
        const val MIN_LENGTH_M: Double = 3.0
        const val MAX_LENGTH_M: Double = 25.0
        const val LENGTH_STEP_M: Double = 0.5
        const val MIN_WEIGHT_T: Double = 1.0
        const val MAX_WEIGHT_T: Double = 60.0
        const val WEIGHT_STEP_T: Double = 0.5
        const val MIN_AXLE_LOAD_T: Double = 0.5
        const val MAX_AXLE_LOAD_T: Double = 16.0
        const val AXLE_LOAD_STEP_T: Double = 0.5
        const val MIN_AXLE_COUNT: Int = 2
        const val MAX_AXLE_COUNT: Int = 8

        /** Typical profile of each type, applied when the type is chosen in Settings. */
        fun preset(type: VehicleType): VehicleProfile = when (type) {
            VehicleType.CAR -> VehicleProfile(type = VehicleType.CAR)
            VehicleType.VAN -> VehicleProfile(
                type = VehicleType.VAN,
                heightM = 2.2,
                widthM = 2.0,
                lengthM = 5.5,
                weightT = 3.5,
                axleLoadT = 2.0,
                axleCount = 2,
                hazmat = false
            )
            VehicleType.TRUCK -> VehicleProfile(
                type = VehicleType.TRUCK,
                heightM = 4.0,
                widthM = 2.55,
                lengthM = 12.0,
                weightT = 19.0,
                axleLoadT = 11.5,
                axleCount = 5,
                hazmat = false
            )
            VehicleType.BUS -> VehicleProfile(
                type = VehicleType.BUS,
                heightM = 3.2,
                widthM = 2.55,
                lengthM = 12.0,
                weightT = 19.0,
                axleLoadT = 11.5,
                axleCount = 2,
                hazmat = false
            )
        }

        /** Rounds a dimension value onto its step grid (e.g. 4.13 → 4.1 for the 0.1 m step). */
        fun snap(value: Double, step: Double): Double {
            if (!value.isFinite() || step <= 0.0) return value
            return (value / step).roundToInt() * step
        }
    }
}
