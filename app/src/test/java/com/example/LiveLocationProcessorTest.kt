package com.example

import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import com.example.location.LocationProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLocationProcessorTest {

    @Test
    fun implausibleGpsJumpIsRejected() {
        val last = GeoPoint(27.6998, 83.4652)
        val fiveKmAway = GeodeticMath.offsetByEnuMeters(last.latitude, last.longitude, 5_000.0, 0.0)
        assertFalse(
            "5 km jump in 1 s must be rejected even with poor accuracy",
            LocationProcessor.isPlausibleJump(last, fiveKmAway, 50f, 1_000L)
        )

        val nearby = GeodeticMath.offsetByEnuMeters(last.latitude, last.longitude, 20.0, 5.0)
        assertTrue(
            "20 m walking update must be accepted",
            LocationProcessor.isPlausibleJump(last, nearby, 10f, 2_000L)
        )
    }

    @Test
    fun smoothingIsStrongerForAccurateFixes() {
        val origin = GeoPoint(27.6998, 83.4652)
        val target = GeoPoint(27.7008, 83.4652)
        val accurate = LocationProcessor.smooth(origin, target, 5f)
        val weak = LocationProcessor.smooth(origin, target, 80f)

        assertTrue("Accurate fix moves more toward the new sample", accurate.latitude > weak.latitude)
        assertTrue("Weak fix still moves in the correct direction", weak.latitude > origin.latitude)
        assertEquals(0.45f, LocationProcessor.smoothingAlpha(5f), 0.0001f)
        assertEquals(0.20f, LocationProcessor.smoothingAlpha(80f), 0.0001f)
    }

    @Test
    fun weakFixesAreNotBakedIntoTheTrail() {
        val origin = GeoPoint(27.6998, 83.4652)
        val tenMetersAway = GeodeticMath.offsetByEnuMeters(origin.latitude, origin.longitude, 10.0, 0.0)

        assertTrue(LocationProcessor.shouldAppendTrailPoint(origin, tenMetersAway, 12f))
        assertFalse("Accuracy worse than 100 m must not be recorded as trail", LocationProcessor.shouldAppendTrailPoint(origin, tenMetersAway, 120f))

        val oneMeterAway = GeodeticMath.offsetByEnuMeters(origin.latitude, origin.longitude, 1.0, 0.0)
        assertFalse("Sub-2 m noise must not bloat the trail", LocationProcessor.shouldAppendTrailPoint(origin, oneMeterAway, 5f))
    }
}
