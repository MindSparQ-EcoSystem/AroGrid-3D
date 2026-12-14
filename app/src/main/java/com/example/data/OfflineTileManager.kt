package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.LruCache
import com.google.android.gms.maps.model.Tile
import com.google.android.gms.maps.model.TileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

enum class OfflineTileStyle(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val urlTemplate: String
) {
    DARK_MATTER(
        id = "carto_dark",
        displayName = "Tactical Dark",
        subtitle = "CartoDB Dark Matter · High-contrast HUD",
        urlTemplate = "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png"
    ),
    VOYAGER_HYBRID(
        id = "carto_voyager",
        displayName = "Voyager Street",
        subtitle = "CartoDB Voyager · Clean daytime roads",
        urlTemplate = "https://a.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png"
    ),
    OPEN_TOPO(
        id = "open_topo",
        displayName = "Topographic",
        subtitle = "OpenTopoMap · Elevation contours",
        urlTemplate = "https://a.tile.opentopomap.org/{z}/{x}/{y}.png"
    );

    companion object {
        fun fromId(id: String): OfflineTileStyle =
            entries.firstOrNull { it.id == id } ?: DARK_MATTER
    }
}

data class TileCoord(val z: Int, val x: Int, val y: Int)

data class DownloadProgress(
    val regionId: Long,
    val regionName: String,
    val completedTiles: Int,
    val totalTiles: Int,
    val bytesDownloaded: Long
) {
    val fraction: Float get() = if (totalTiles <= 0) 0f else (completedTiles.toFloat() / totalTiles).coerceIn(0f, 1f)
}

object SlippyMapMath {
    fun latLngToTile(lat: Double, lng: Double, zoom: Int): TileCoord {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val n = 1 shl zoom
        val x = floor((lng + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(clampedLat)
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        return TileCoord(zoom, x, y)
    }

    fun latLngToWorldPixel(lat: Double, lng: Double, zoom: Double, tileSize: Double = 256.0): Pair<Double, Double> {
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val scale = tileSize * 2.0.pow(zoom)
        val x = (lng + 180.0) / 360.0 * scale
        val latRad = Math.toRadians(clampedLat)
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
        return x to y
    }

    fun worldPixelToLatLng(worldX: Double, worldY: Double, zoom: Double, tileSize: Double = 256.0): Pair<Double, Double> {
        val scale = tileSize * 2.0.pow(zoom)
        val lng = (worldX / scale) * 360.0 - 180.0
        val n = PI - 2.0 * PI * (worldY / scale)
        val lat = Math.toDegrees(atan(sinh(n)))
        return lat.coerceIn(-85.0511, 85.0511) to ((lng + 540.0) % 360.0 - 180.0)
    }

    fun enumerateTiles(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        minZoom: Int,
        maxZoom: Int,
        maxTileCap: Int = 600
    ): List<TileCoord> {
        val result = mutableListOf<TileCoord>()
        for (z in minZoom..maxZoom) {
            val topLeft = latLngToTile(maxLat, minLng, z)
            val bottomRight = latLngToTile(minLat, maxLng, z)
            val startX = min(topLeft.x, bottomRight.x)
            val endX = max(topLeft.x, bottomRight.x)
            val startY = min(topLeft.y, bottomRight.y)
            val endY = max(topLeft.y, bottomRight.y)
            for (x in startX..endX) {
                for (y in startY..endY) {
                    result.add(TileCoord(z, x, y))
                    if (result.size >= maxTileCap) return result
                }
            }
        }
        return result
    }

    fun estimateTileCount(
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        minZoom: Int,
        maxZoom: Int
    ): Int {
        var total = 0
        for (z in minZoom..maxZoom) {
            val topLeft = latLngToTile(maxLat, minLng, z)
            val bottomRight = latLngToTile(minLat, maxLng, z)
            val dx = (max(topLeft.x, bottomRight.x) - min(topLeft.x, bottomRight.x) + 1)
            val dy = (max(topLeft.y, bottomRight.y) - min(topLeft.y, bottomRight.y) + 1)
            total += dx * dy
        }
        return total
    }
}

class OfflineTileManager(context: Context) {
    private val appContext = context.applicationContext
    private val cacheRoot = File(appContext.filesDir, "offline_tiles").apply { mkdirs() }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // In-memory LRU bitmap cache for smooth 60 FPS offline 3D canvas rendering
    private val bitmapCache = object : LruCache<String, Bitmap>(160) {}
    private val inFlightFetches = ConcurrentHashMap.newKeySet<String>()

    private val _tileRevision = MutableStateFlow(0L)
    val tileRevision: StateFlow<Long> = _tileRevision.asStateFlow()

    private val _activeDownload = MutableStateFlow<DownloadProgress?>(null)
    val activeDownload: StateFlow<DownloadProgress?> = _activeDownload.asStateFlow()

    private val _totalCacheBytes = MutableStateFlow(0L)
    val totalCacheBytes: StateFlow<Long> = _totalCacheBytes.asStateFlow()

    private var downloadJob: Job? = null

    init {
        refreshCacheSize()
    }

    fun tileFile(style: OfflineTileStyle, z: Int, x: Int, y: Int): File {
        return File(cacheRoot, "${style.id}/$z/$x/$y.png")
    }

    fun hasCachedTile(style: OfflineTileStyle, z: Int, x: Int, y: Int): Boolean {
        val file = tileFile(style, z, x, y)
        return file.exists() && file.length() > 0
    }

    /**
     * Reads tile bitmap synchronously from memory or local disk.
     * If missing and allowNetworkFetch is true (online mode), schedules a background fetch & disk cache.
     */
    fun getTileBitmap(
        style: OfflineTileStyle,
        z: Int,
        x: Int,
        y: Int,
        allowNetworkFetch: Boolean,
        scope: CoroutineScope
    ): Bitmap? {
        val key = "${style.id}/$z/$x/$y"
        bitmapCache.get(key)?.let { return it }

        val file = tileFile(style, z, x, y)
        if (file.exists() && file.length() > 0) {
            val decoded = BitmapFactory.decodeFile(file.absolutePath)
            if (decoded != null) {
                bitmapCache.put(key, decoded)
                return decoded
            }
        }

        if (allowNetworkFetch && inFlightFetches.add(key)) {
            scope.launch(Dispatchers.IO) {
                try {
                    val bytes = fetchAndCacheTileBytes(style, z, x, y)
                    if (bytes != null) {
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            bitmapCache.put(key, bmp)
                            _tileRevision.value = _tileRevision.value + 1
                        }
                    }
                } finally {
                    inFlightFetches.remove(key)
                }
            }
        }
        return null
    }

    /**
     * Google Maps TileProvider backed strictly by local offline tile cache (or fallback across cached styles).
     */
    fun createLocalDiskTileProvider(preferredStyle: OfflineTileStyle): TileProvider {
        return TileProvider { x, y, zoom ->
            val preferredFile = tileFile(preferredStyle, zoom, x, y)
            val fileToRead = when {
                preferredFile.exists() && preferredFile.length() > 0 -> preferredFile
                else -> OfflineTileStyle.entries
                    .map { tileFile(it, zoom, x, y) }
                    .firstOrNull { it.exists() && it.length() > 0 }
            }
            if (fileToRead != null) {
                try {
                    val bytes = fileToRead.readBytes()
                    Tile(256, 256, bytes)
                } catch (_: Exception) {
                    TileProvider.NO_TILE
                }
            } else {
                TileProvider.NO_TILE
            }
        }
    }

    suspend fun downloadRegion(
        regionId: Long,
        regionName: String,
        minLat: Double,
        maxLat: Double,
        minLng: Double,
        maxLng: Double,
        minZoom: Int,
        maxZoom: Int,
        style: OfflineTileStyle,
        onProgress: suspend (completed: Int, total: Int, bytes: Long) -> Unit,
        onFinished: suspend (completed: Int, total: Int, bytes: Long, status: String) -> Unit
    ) {
        val tiles = SlippyMapMath.enumerateTiles(minLat, maxLat, minLng, maxLng, minZoom, maxZoom, maxTileCap = 450)
        val total = tiles.size
        val completedCounter = AtomicInteger(0)
        val bytesCounter = AtomicLong(0L)
        val semaphore = Semaphore(4)

        _activeDownload.value = DownloadProgress(regionId, regionName, 0, total, 0L)

        withContext(Dispatchers.IO) {
            try {
                coroutineScope {
                    downloadJob = coroutineContext[Job]
                    tiles.map { coord ->
                        async {
                            if (!isActive) return@async
                            semaphore.withPermit {
                                val file = tileFile(style, coord.z, coord.x, coord.y)
                                val size = if (file.exists() && file.length() > 0) {
                                    file.length()
                                } else {
                                    fetchAndCacheTileBytes(style, coord.z, coord.x, coord.y)?.size?.toLong() ?: 0L
                                }
                                val done = completedCounter.incrementAndGet()
                                val totalBytes = bytesCounter.addAndGet(size)
                                if (done % 4 == 0 || done == total) {
                                    _activeDownload.value = DownloadProgress(
                                        regionId = regionId,
                                        regionName = regionName,
                                        completedTiles = done,
                                        totalTiles = total,
                                        bytesDownloaded = totalBytes
                                    )
                                    onProgress(done, total, totalBytes)
                                }
                            }
                        }
                    }.awaitAll()
                }
                val finalDone = completedCounter.get()
                val finalBytes = bytesCounter.get()
                val finalStatus = if (finalDone == total && finalBytes > 0L) "READY" else "PARTIAL"
                _activeDownload.value = null
                _tileRevision.value = _tileRevision.value + 1
                refreshCacheSize()
                onFinished(finalDone, total, finalBytes, finalStatus)
            } catch (_: Exception) {
                val finalDone = completedCounter.get()
                val finalBytes = bytesCounter.get()
                _activeDownload.value = null
                refreshCacheSize()
                onFinished(finalDone, total, finalBytes, if (finalDone > 0) "PARTIAL" else "FAILED")
            }
        }
    }

    fun cancelActiveDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _activeDownload.value = null
    }

    suspend fun deleteRegionTiles(region: OfflineRegionEntity) {
        withContext(Dispatchers.IO) {
            val style = OfflineTileStyle.fromId(region.tileStyle)
            val tiles = SlippyMapMath.enumerateTiles(
                region.minLat, region.maxLat, region.minLng, region.maxLng,
                region.minZoom, region.maxZoom, maxTileCap = 600
            )
            tiles.forEach { coord ->
                val f = tileFile(style, coord.z, coord.x, coord.y)
                if (f.exists()) f.delete()
                bitmapCache.remove("${style.id}/${coord.z}/${coord.x}/${coord.y}")
            }
            _tileRevision.value = _tileRevision.value + 1
            refreshCacheSize()
        }
    }

    fun refreshCacheSize() {
        val total = cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        _totalCacheBytes.value = total
    }

    private fun fetchAndCacheTileBytes(style: OfflineTileStyle, z: Int, x: Int, y: Int): ByteArray? {
        val url = style.urlTemplate
            .replace("{z}", z.toString())
            .replace("{x}", x.toString())
            .replace("{y}", y.toString())
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AeroGrid3D-Android-DroneGCS/1.0")
            .build()
        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                if (bytes.isEmpty()) return null
                val targetFile = tileFile(style, z, x, y)
                targetFile.parentFile?.mkdirs()
                targetFile.writeBytes(bytes)
                bytes
            }
        } catch (_: Exception) {
            null
        }
    }
}

class ConnectivityMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val _isOnline = MutableStateFlow(checkCurrentConnectivity())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _isOnline.value = checkCurrentConnectivity()
        }

        override fun onLost(network: Network) {
            _isOnline.value = checkCurrentConnectivity()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _isOnline.value = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    init {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
        } catch (_: Exception) {
            _isOnline.value = checkCurrentConnectivity()
        }
    }

    private fun checkCurrentConnectivity(): Boolean {
        val active = connectivityManager.activeNetwork ?: return false
        val caps = connectivityManager.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun unregister() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
            // Safe ignore
        }
    }
}
