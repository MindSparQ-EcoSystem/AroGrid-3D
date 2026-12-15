package com.example.data.offline

/**
 * Pure progress/stall helpers shared by the offline worker, repository and unit tests.
 *
 * The MapLibre region is the expensive part of a download. DEM tiles are small and
 * normally finish first, which is why a stalled region used to sit at exactly 15%.
 */
object OfflineDownloadProgress {
    private const val MAP_WEIGHT = 0.85f
    private const val DEM_WEIGHT = 0.15f

    const val DEFAULT_STALL_THRESHOLD_MS = 90_000L

    /**
     * True when every MapLibre resource and DEM tile tracked for a region is
     * already on disk. Used to promote a 100% region before WorkManager can
     * restart and leave it stuck in DOWNLOADING.
     */
    fun isCountsComplete(
        completedResources: Long,
        requiredResources: Long,
        demTilesDownloaded: Int,
        demTilesTotal: Int
    ): Boolean = requiredResources > 0L &&
        completedResources >= requiredResources &&
        (demTilesTotal <= 0 || demTilesDownloaded >= demTilesTotal)

    data class Snapshot(
        val completedResources: Long,
        val requiredResources: Long
    )

    fun fraction(
        completedResources: Long,
        requiredResources: Long,
        demTilesDownloaded: Int,
        demTilesTotal: Int,
        completed: Boolean = false
    ): Float {
        val mapFraction = if (requiredResources > 0L) {
            (completedResources.toFloat() / requiredResources.toFloat()).coerceIn(0f, 1f)
        } else if (completed) {
            1f
        } else {
            0f
        }
        val demFraction = if (demTilesTotal > 0) {
            (demTilesDownloaded.toFloat() / demTilesTotal.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        return (mapFraction * MAP_WEIGHT + demFraction * DEM_WEIGHT).coerceIn(0f, 1f)
    }

    /**
     * A region is stalled only when its resource counts have not changed while work
     * was still pending. A changing required count means MapLibre is still parsing
     * the style and discovering new sources, so that is not a stall.
     */
    fun isStalled(
        before: Snapshot,
        after: Snapshot,
        elapsedMs: Long,
        thresholdMs: Long = DEFAULT_STALL_THRESHOLD_MS
    ): Boolean {
        if (elapsedMs < thresholdMs) return false
        if (after.requiredResources <= after.completedResources) return false
        return before == after
    }
}
