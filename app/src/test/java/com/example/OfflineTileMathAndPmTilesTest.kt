package com.example

import com.example.data.PmTilesHeaderParser
import com.example.data.PmTilesVectorSchema
import com.example.data.offline.GeoBoundingBox
import com.example.data.offline.OfflineDetailPreset
import com.example.data.offline.OfflineDownloadProgress
import com.example.data.offline.TileMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OfflineTileMathAndPmTilesTest {

    @Test
    fun tileEstimate_butwal3kmStandardSatellite_isReasonableAndUnderCap() {
        val box = GeoBoundingBox.fromCenterRadiusKm(27.6998, 83.4652, 3.2)
        val estimate = TileMath.estimateOfflineRegion(box, OfflineDetailPreset.STANDARD, isSatelliteHybrid = true)

        assertTrue("Vector tile count should be positive", estimate.vectorTileCount > 50L)
        assertTrue("DEM tile count should be positive", estimate.demTileCount > 0L)
        assertTrue("4 km Standard region should stay well under 150 MB cap", !estimate.exceedsHardCap)
        assertTrue("Estimated MB should be > 1 MB", estimate.estimatedMb > 1.0)
    }

    @Test
    fun tileEstimate_hugeAreaHighDetail_triggersHardCap() {
        val box = GeoBoundingBox.fromCenterRadiusKm(27.7006, 83.4483, 25.0)
        val estimate = TileMath.estimateOfflineRegion(box, OfflineDetailPreset.HIGH)

        assertTrue("25 km radius at Z10-17 must exceed 150 MB / 12,000 tile hard cap", estimate.exceedsHardCap)
    }

    @Test
    fun pmTilesParser_readsV3HeaderBoundsAndProtomapsSchema() {
        val jsonMeta = """{"name":"Butwal Protomaps","attribution":"© OSM","vector_layers":[{"id":"earth"},{"id":"roads"},{"id":"buildings"}]}"""
            .toByteArray(Charsets.UTF_8)
        val header = ByteArray(127)
        "PMTiles".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        header[7] = 3 // v3

        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(24, 127L) // json_metadata_offset
        buf.putLong(32, jsonMeta.size.toLong()) // json_metadata_length
        header[97] = 1 // internal_compression = none
        header[100] = 8 // minZoom
        header[101] = 15 // maxZoom
        buf.putInt(102, (83.40 * 10_000_000).toInt()) // minLng
        buf.putInt(106, (27.65 * 10_000_000).toInt()) // minLat
        buf.putInt(110, (83.52 * 10_000_000).toInt()) // maxLng
        buf.putInt(114, (27.76 * 10_000_000).toInt()) // maxLat

        val tempFile = File.createTempFile("test_protomaps", ".pmtiles")
        try {
            tempFile.writeBytes(header + jsonMeta)
            val parsed = PmTilesHeaderParser.parse(tempFile)
            assertNotNull(parsed)
            parsed!!
            assertEquals(3, parsed.version)
            assertEquals(8, parsed.minZoom)
            assertEquals(15, parsed.maxZoom)
            assertEquals(27.65, parsed.minLat, 0.001)
            assertEquals(27.76, parsed.maxLat, 0.001)
            assertEquals(83.40, parsed.minLng, 0.001)
            assertEquals(83.52, parsed.maxLng, 0.001)
            assertEquals("Butwal Protomaps", parsed.title)
            assertEquals(PmTilesVectorSchema.PROTOMAPS, parsed.schema)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun pmTilesSchemaDetection_identifiesOpenMapTiles() {
        val omtJson = """{"vector_layers":[{"id":"water"},{"id":"transportation"},{"id":"building"}]}"""
        assertEquals(PmTilesVectorSchema.OPENMAPTILES, PmTilesHeaderParser.detectSchemaFromMetadataJson(omtJson))
        assertFalse(PmTilesHeaderParser.detectSchemaFromMetadataJson(omtJson) == PmTilesVectorSchema.PROTOMAPS)
    }

    @Test
    fun offlineProgress_demFinishesFirst_reportsFifteenPercentUntilMapProgresses() {
        assertEquals(
            0.15f,
            OfflineDownloadProgress.fraction(
                completedResources = 0L,
                requiredResources = 1L,
                demTilesDownloaded = 22,
                demTilesTotal = 22
            ),
            0.001f
        )
        assertEquals(
            0.575f,
            OfflineDownloadProgress.fraction(
                completedResources = 200L,
                requiredResources = 400L,
                demTilesDownloaded = 22,
                demTilesTotal = 22
            ),
            0.001f
        )
        assertEquals(
            1f,
            OfflineDownloadProgress.fraction(
                completedResources = 400L,
                requiredResources = 400L,
                demTilesDownloaded = 22,
                demTilesTotal = 22,
                completed = true
            ),
            0.001f
        )
    }

    @Test
    fun offlineCountsComplete_detectsFullyDownloadedRegionBeforeWorkerRestart() {
        assertTrue(
            OfflineDownloadProgress.isCountsComplete(
                completedResources = 3574L,
                requiredResources = 3574L,
                demTilesDownloaded = 22,
                demTilesTotal = 22
            )
        )
        assertFalse(
            OfflineDownloadProgress.isCountsComplete(
                completedResources = 3573L,
                requiredResources = 3574L,
                demTilesDownloaded = 22,
                demTilesTotal = 22
            )
        )
        assertFalse(
            OfflineDownloadProgress.isCountsComplete(
                completedResources = 3574L,
                requiredResources = 3574L,
                demTilesDownloaded = 21,
                demTilesTotal = 22
            )
        )
        assertFalse(
            OfflineDownloadProgress.isCountsComplete(
                completedResources = 0L,
                requiredResources = 0L,
                demTilesDownloaded = 0,
                demTilesTotal = 0
            )
        )
    }

    @Test
    fun offlineStallDetection_onlyFiresWhenPendingCountsStopChanging() {
        val stuck = OfflineDownloadProgress.Snapshot(0L, 1L)
        assertTrue(
            OfflineDownloadProgress.isStalled(
                before = stuck,
                after = stuck,
                elapsedMs = OfflineDownloadProgress.DEFAULT_STALL_THRESHOLD_MS
            )
        )
        assertFalse(
            OfflineDownloadProgress.isStalled(
                before = stuck,
                after = stuck,
                elapsedMs = OfflineDownloadProgress.DEFAULT_STALL_THRESHOLD_MS - 1L
            )
        )
        assertFalse(
            OfflineDownloadProgress.isStalled(
                before = stuck,
                after = OfflineDownloadProgress.Snapshot(0L, 400L),
                elapsedMs = OfflineDownloadProgress.DEFAULT_STALL_THRESHOLD_MS
            )
        )
        assertFalse(
            OfflineDownloadProgress.isStalled(
                before = stuck,
                after = OfflineDownloadProgress.Snapshot(1L, 1L),
                elapsedMs = OfflineDownloadProgress.DEFAULT_STALL_THRESHOLD_MS
            )
        )
    }
}
