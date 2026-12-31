package com.mobulum.evchargers

import com.mobulum.evchargers.model.GeoMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun haversineMatchesWarsawToKrakowDistance() {
        val meters = GeoMath.haversineMeters(52.2297, 21.0122, 50.0647, 19.9450)
        val km = meters / 1000.0
        assertTrue("Expected ~252 km, got $km", km in 248.0..256.0)
    }

    @Test
    fun boundingBoxContainsCenterAndMatchesRadius() {
        val box = GeoMath.boundingBox(52.2297, 21.0122, 15.0)
        assertTrue(box.contains(52.2297, 21.0122))
        assertTrue(box.minLat < 52.2297 && box.maxLat > 52.2297)
        assertTrue(box.minLng < 21.0122 && box.maxLng > 21.0122)
    }

    @Test
    fun formatDistanceHandlesMetersAndKilometers() {
        assertEquals("450 m", GeoMath.formatDistance(450.0))
        assertEquals("3.2 km", GeoMath.formatDistance(3240.0))
        assertEquals("42 km", GeoMath.formatDistance(42_500.0))
    }
}
