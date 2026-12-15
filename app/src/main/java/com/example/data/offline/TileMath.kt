package com.example.data.offline

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

data class GeoBoundingBox(
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double
) {
    val centerLat: Double get() = (minLat + maxLat) / 2.0
    val centerLng: Double get() = (minLng + maxLng) / 2.0

    fun contains(lat: Double, lng: Double): Boolean =
        lat in minLat..maxLat && lng in minLng..maxLng

    companion object {
        private const val METERS_PER_DEG_LAT = 111_320.0

        fun fromCenterRadiusKm(lat: Double, lng: Double, radiusKm: Double): GeoBoundingBox {
            val safeRadiusKm = radiusKm.coerceIn(0.5, 25.0)
            val dLat = (safeRadiusKm * 1000.0) / METERS_PER_DEG_LAT
            val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.1)
            val dLng = (safeRadiusKm * 1000.0) / (METERS_PER_DEG_LAT * cosLat)
            return GeoBoundingBox(
                minLat = (lat - dLat).coerceIn(-85.0, 85.0),
                maxLat = (lat + dLat).coerceIn(-85.0, 85.0),
                minLng = (lng - dLng).coerceIn(-180.0, 180.0),
                maxLng = (lng + dLng).coerceIn(-180.0, 180.0)
            )
        }
    }
}

enum class OfflineDetailPreset(
    val id: String,
    val label: String,
    val minZoom: Int,
    val maxZoom: Int,
    val avgVectorTileBytes: Long
) {
    BASIC("BASIC", "Basic (Z10–14)", 10, 14, 13_500L),
    STANDARD("STANDARD", "Standard 3D (Z10–16)", 10, 16, 17_500L),
    HIGH("HIGH", "High Detail 3D (Z10–17)", 10, 17, 20_500L)
}

data class TileCoordinate(val z: Int, val x: Int, val y: Int)

data class OfflineEstimate(
    val vectorTileCount: Long,
    val demTileCount: Long,
    val estimatedTotalBytes: Long
) {
    val estimatedMb: Double get() = estimatedTotalBytes / (1024.0 * 1024.0)
    val isSoftWarning: Boolean get() = estimatedTotalBytes > TileMath.SOFT_WARN_BYTES
    val exceedsHardCap: Boolean
        get() = estimatedTotalBytes > TileMath.HARD_CAP_BYTES || vectorTileCount > TileMath.MAX_VECTOR_TILES
}

object TileMath {
    const val SOFT_WARN_BYTES: Long = 80L * 1024L * 1024L
    const val HARD_CAP_BYTES: Long = 150L * 1024L * 1024L
    const val MAX_VECTOR_TILES: Long = 12_000L
    const val AVG_DEM_TILE_BYTES: Long = 38_000L
    const val STYLE_OVERHEAD_BYTES: Long = 1_800_000L // glyphs + sprites + style JSON

    fun latLngToTileXY(lat: Double, lng: Double, zoom: Int): Pair<Int, Int> {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val n = 1 shl zoom
        val x = floor((lng + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(clampedLat)
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    fun countTilesAtZoom(box: GeoBoundingBox, zoom: Int): Long {
        val (x0, yTop) = latLngToTileXY(box.maxLat, box.minLng, zoom)
        val (x1, yBottom) = latLngToTileXY(box.minLat, box.maxLng, zoom)
        val minX = minOf(x0, x1)
        val maxX = maxOf(x0, x1)
        val minY = minOf(yTop, yBottom)
        val maxY = maxOf(yTop, yBottom)
        return (maxX - minX + 1L) * (maxY - minY + 1L)
    }

    fun enumerateTiles(box: GeoBoundingBox, minZoom: Int, maxZoom: Int, maxCount: Int = 2500): List<TileCoordinate> {
        val out = mutableListOf<TileCoordinate>()
        for (z in minZoom..maxZoom) {
            val (x0, yTop) = latLngToTileXY(box.maxLat, box.minLng, z)
            val (x1, yBottom) = latLngToTileXY(box.minLat, box.maxLng, z)
            val minX = minOf(x0, x1)
            val maxX = maxOf(x0, x1)
            val minY = minOf(yTop, yBottom)
            val maxY = maxOf(yTop, yBottom)
            for (x in minX..maxX) {
                for (y in minY..maxY) {
                    if (out.size >= maxCount) return out
                    out.add(TileCoordinate(z, x, y))
                }
            }
        }
        return out
    }

    fun estimateOfflineRegion(
        box: GeoBoundingBox,
        detail: OfflineDetailPreset,
        isSatelliteHybrid: Boolean = true
    ): OfflineEstimate {
        var vectorTiles = 0L
        for (z in detail.minZoom..detail.maxZoom) {
            vectorTiles += countTilesAtZoom(box, z)
        }
        val demMaxZoom = minOf(13, detail.maxZoom)
        var demTiles = 0L
        for (z in 8..demMaxZoom) {
            demTiles += countTilesAtZoom(box, z)
        }
        val perTileBytes = detail.avgVectorTileBytes + if (isSatelliteHybrid) 18_500L else 0L
        val totalBytes = STYLE_OVERHEAD_BYTES +
            vectorTiles * perTileBytes +
            demTiles * AVG_DEM_TILE_BYTES
        return OfflineEstimate(
            vectorTileCount = vectorTiles,
            demTileCount = demTiles,
            estimatedTotalBytes = totalBytes
        )
    }
}
