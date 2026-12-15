package com.example.location

import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath

/**
 * Pure location-quality logic shared by the live GPS engine and unit tests.
 * It never invents precision: weak fixes keep their reported accuracy and are
 * excluded from the recorded breadcrumb trail above [LOW_QUALITY_TRAIL_M].
 */
object LocationProcessor {
    const val LOW_ACCURACY_WARNING_M = 30f
    const val LOW_QUALITY_TRAIL_M = 100f
    private const val MIN_TRAIL_STEP_M = 2.0

    fun plausibleJumpLimitMeters(accuracyMeters: Float, elapsedMs: Long): Double {
        val boundedElapsed = elapsedMs.coerceIn(0L, 60_000L)
        return 80.0 + accuracyMeters.coerceAtMost(200f) * 3.0 + boundedElapsed * 0.11
    }

    fun isPlausibleJump(
        from: GeoPoint,
        to: GeoPoint,
        accuracyMeters: Float,
        elapsedMs: Long
    ): Boolean {
        val distance = GeodeticMath.distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude)
        val limit = plausibleJumpLimitMeters(accuracyMeters, elapsedMs)
        return distance <= limit || distance <= 200.0
    }

    fun smoothingAlpha(accuracyMeters: Float): Float = when {
        accuracyMeters <= 10f -> 0.45f
        accuracyMeters <= LOW_ACCURACY_WARNING_M -> 0.32f
        else -> 0.20f
    }

    fun smooth(previous: GeoPoint?, raw: GeoPoint, accuracyMeters: Float): GeoPoint {
        if (previous == null) return raw
        val alpha = smoothingAlpha(accuracyMeters)
        return GeoPoint(
            latitude = previous.latitude + (raw.latitude - previous.latitude) * alpha,
            longitude = previous.longitude + (raw.longitude - previous.longitude) * alpha
        )
    }

    fun isTrailQuality(accuracyMeters: Float): Boolean = accuracyMeters <= LOW_QUALITY_TRAIL_M

    fun shouldAppendTrailPoint(lastTrail: GeoPoint?, next: GeoPoint, accuracyMeters: Float): Boolean {
        if (!isTrailQuality(accuracyMeters) || lastTrail == null) return isTrailQuality(accuracyMeters)
        return GeodeticMath.distanceMeters(
            lastTrail.latitude, lastTrail.longitude, next.latitude, next.longitude
        ) >= MIN_TRAIL_STEP_M
    }
}
