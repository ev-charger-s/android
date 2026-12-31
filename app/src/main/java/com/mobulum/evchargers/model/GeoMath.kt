package com.mobulum.evchargers.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoPoint(
    val lat: Double,
    val lng: Double,
)

data class BoundingBox(
    val minLng: Double,
    val minLat: Double,
    val maxLng: Double,
    val maxLat: Double,
) {
    fun contains(lat: Double, lng: Double): Boolean =
        lat in minLat..maxLat && lng in minLng..maxLng

    /** Approximate degree-squared area for prioritizing tighter matching country bboxes. */
    val approxArea: Double
        get() = max(0.0, maxLng - minLng) * max(0.0, maxLat - minLat)
}

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val KM_PER_DEG_LAT = 111.32

    fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val sinDLat = sin(dLat / 2.0)
        val sinDLng = sin(dLng / 2.0)
        val a = sinDLat * sinDLat + cos(rLat1) * cos(rLat2) * sinDLng * sinDLng
        val c = 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_METERS * c
    }

    fun boundingBox(lat: Double, lng: Double, radiusKm: Double): BoundingBox {
        val latDelta = radiusKm / KM_PER_DEG_LAT
        val cosLat = max(0.1, cos(lat * PI / 180.0))
        val lngDelta = radiusKm / (KM_PER_DEG_LAT * cosLat)
        return BoundingBox(
            minLng = max(-180.0, lng - lngDelta),
            minLat = max(-90.0, lat - latDelta),
            maxLng = min(180.0, lng + lngDelta),
            maxLat = min(90.0, lat + latDelta),
        )
    }

    fun formatDistance(meters: Double): String {
        return when {
            meters < 1000.0 -> "${meters.toInt().coerceAtLeast(1)} m"
            meters < 10_000.0 -> String.format("%.1f km", meters / 1000.0)
            else -> "${(meters / 1000.0).toInt()} km"
        }
    }
}
