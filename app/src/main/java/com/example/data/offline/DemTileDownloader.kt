package com.example.data.offline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class DemDownloadResult(
    val downloadedCount: Int,
    val totalCount: Int,
    val totalBytes: Long
)

/**
 * Downloads AWS Open Data Terrarium DEM tiles (z8..z13) for a geographic bounding box into
 * `${filesDir}/dem_terrarium_cache/{z}/{x}/{y}.png` so both physics terrain-following and
 * MapLibre HillshadeLayer work 100% offline.
 */
class DemTileDownloader(context: Context) {

    private val demCacheDir = File(context.applicationContext.filesDir, "dem_terrarium_cache").apply { mkdirs() }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun downloadDemForRegion(
        box: GeoBoundingBox,
        maxZoom: Int,
        onProgress: suspend (done: Int, total: Int, bytes: Long) -> Unit
    ): DemDownloadResult = withContext(Dispatchers.IO) {
        val demMaxZoom = minOf(13, maxZoom).coerceAtLeast(8)
        val tiles = TileMath.enumerateTiles(box, minZoom = 8, maxZoom = demMaxZoom, maxCount = 600)
        val total = tiles.size
        if (total == 0) {
            return@withContext DemDownloadResult(0, 0, 0L)
        }

        val doneCounter = AtomicInteger(0)
        val byteCounter = AtomicLong(0L)
        val semaphore = Semaphore(3)

        coroutineScope {
            tiles.map { tile ->
                async {
                    semaphore.withPermit {
                        val file = File(demCacheDir, "${tile.z}/${tile.x}/${tile.y}.png")
                        if (file.exists() && file.length() > 0L) {
                            byteCounter.addAndGet(file.length())
                        } else {
                            downloadSingleTile(tile, file)?.let { bytes ->
                                byteCounter.addAndGet(bytes)
                            }
                        }
                        val done = doneCounter.incrementAndGet()
                        if (done == total || done % 4 == 0) {
                            onProgress(done, total, byteCounter.get())
                        }
                    }
                }
            }.awaitAll()
        }

        DemDownloadResult(
            downloadedCount = doneCounter.get(),
            totalCount = total,
            totalBytes = byteCounter.get()
        )
    }

    private fun downloadSingleTile(tile: TileCoordinate, destFile: File): Long? {
        return try {
            val url = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/${tile.z}/${tile.x}/${tile.y}.png"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "AeroGrid3D-MindSparQ/1.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                destFile.parentFile?.mkdirs()
                destFile.writeBytes(bytes)
                bytes.size.toLong()
            }
        } catch (_: Exception) {
            null
        }
    }
}
