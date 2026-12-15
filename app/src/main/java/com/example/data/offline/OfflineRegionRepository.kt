package com.example.data.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.AeroGridDatabase
import com.example.data.CopernicusTerrainEngine
import com.example.data.DroneDao
import com.example.data.OfflineRegionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.abs
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Coordinates MapLibre Native OfflineManager vector/style/glyph downloads alongside
 * AWS Terrarium DEM tiles so downloaded regions render identically offline with 3D buildings & hillshade.
 */
class OfflineRegionRepository private constructor(
    private val appContext: Context,
    private val dao: DroneDao,
    private val demDownloader: DemTileDownloader
) {
    private var terrainEngineRef: CopernicusTerrainEngine? = null
    private val reconcileScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        // A process can be killed between the final tile write and the Room status
        // update. Promote such regions on the next launch instead of leaving a
        // misleading "DOWNLOADING 100%" row.
        reconcileScope.launch {
            runCatching { reconcileFinishedRegions() }
        }
    }

    fun attachTerrainEngine(engine: CopernicusTerrainEngine) {
        terrainEngineRef = engine
    }

    private suspend fun reconcileFinishedRegions() {
        dao.observeOfflineRegions().first().forEach { region ->
            val countsComplete = OfflineDownloadProgress.isCountsComplete(
                completedResources = region.completedResources,
                requiredResources = region.requiredResources,
                demTilesDownloaded = region.demTilesDownloaded,
                demTilesTotal = region.demTilesTotal
            )
            if (countsComplete && region.status != "COMPLETED") {
                // Cancel any stale WorkManager retry first: otherwise it can wake
                // up later, set the row back to DOWNLOADING, and hang on an
                // already-complete MapLibre region forever.
                WorkManager.getInstance(appContext).cancelUniqueWork(workName(region.id))
                dao.updateOfflineRegion(region.copy(status = "COMPLETED", errorMessage = null))
            }
        }
    }

    val offlineRegions: Flow<List<OfflineRegionEntity>> = dao.observeOfflineRegions()

    suspend fun enqueueRegionDownload(
        name: String,
        styleUrl: String,
        styleLabel: String,
        box: GeoBoundingBox,
        detail: OfflineDetailPreset
    ): Result<Long> {
        val cleanName = name.trim().ifBlank { "Offline Area" }

        // The same area/style is already tracked. Resume it instead of creating a
        // second MapLibre region and downloading every tile twice.
        val existing = dao.observeOfflineRegions().first().firstOrNull { region ->
            region.name == cleanName &&
                region.styleUrl == styleUrl &&
                region.minZoom == detail.minZoom &&
                region.maxZoom == detail.maxZoom &&
                abs(region.minLat - box.minLat) < 1e-6 &&
                abs(region.maxLat - box.maxLat) < 1e-6 &&
                abs(region.minLng - box.minLng) < 1e-6 &&
                abs(region.maxLng - box.maxLng) < 1e-6
        }
        if (existing != null) {
            if (existing.status == "COMPLETED") {
                WorkManager.getInstance(appContext).cancelUniqueWork(workName(existing.id))
            } else {
                enqueueWorker(existing.id)
            }
            return Result.success(existing.id)
        }

        val estimate = TileMath.estimateOfflineRegion(box, detail)
        if (estimate.exceedsHardCap) {
            return Result.failure(
                IllegalArgumentException(
                    "Selected area (~%.1f MB, ${estimate.vectorTileCount} tiles) exceeds 150 MB / 12,000 tile limit. Reduce radius or detail.".format(
                        estimate.estimatedMb
                    )
                )
            )
        }

        val entity = OfflineRegionEntity(
            name = cleanName,
            styleUrl = styleUrl,
            styleLabel = styleLabel,
            minLat = box.minLat,
            maxLat = box.maxLat,
            minLng = box.minLng,
            maxLng = box.maxLng,
            minZoom = detail.minZoom,
            maxZoom = detail.maxZoom,
            demTilesTotal = estimate.demTileCount.toInt(),
            status = "QUEUED"
        )
        val regionId = dao.insertOfflineRegion(entity)
        enqueueWorker(regionId)
        return Result.success(regionId)
    }

    suspend fun pauseDownload(regionId: Long) {
        WorkManager.getInstance(appContext).cancelUniqueWork(workName(regionId))
        val entity = dao.getOfflineRegionById(regionId) ?: return
        if (entity.status == "COMPLETED") return
        dao.updateOfflineRegion(entity.copy(status = "PAUSED"))
        if (entity.maplibreRegionId > 0L) {
            withContext(Dispatchers.Main) {
                runCatching {
                    MapLibre.getInstance(appContext)
                    val om = OfflineManager.getInstance(appContext)
                    om.getOfflineRegion(entity.maplibreRegionId, object : OfflineManager.GetOfflineRegionCallback {
                        override fun onRegion(region: OfflineRegion) {
                            region.setObserver(null)
                            region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        }
                        override fun onRegionNotFound() = Unit
                        override fun onError(error: String) = Unit
                    })
                }
            }
        }
    }

    suspend fun resumeDownload(regionId: Long) {
        val entity = dao.getOfflineRegionById(regionId) ?: return
        dao.updateOfflineRegion(entity.copy(status = "QUEUED", errorMessage = null))
        enqueueWorker(regionId)
    }

    suspend fun redownloadRegion(regionId: Long) {
        val entity = dao.getOfflineRegionById(regionId) ?: return
        dao.updateOfflineRegion(
            entity.copy(
                status = "QUEUED",
                errorMessage = null,
                completedResources = 0L,
                demTilesDownloaded = 0
            )
        )
        enqueueWorker(regionId)
    }

    suspend fun deleteRegion(regionId: Long) {
        WorkManager.getInstance(appContext).cancelUniqueWork(workName(regionId))
        val entity = dao.getOfflineRegionById(regionId)
        if (entity != null && entity.maplibreRegionId > 0L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        MapLibre.getInstance(appContext)
                        val om = OfflineManager.getInstance(appContext)
                        om.getOfflineRegion(entity.maplibreRegionId, object : OfflineManager.GetOfflineRegionCallback {
                            override fun onRegion(region: OfflineRegion) {
                                region.setObserver(null)
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                    override fun onDelete() {
                                        if (cont.isActive) cont.resume(Unit)
                                    }
                                    override fun onError(error: String) {
                                        if (cont.isActive) cont.resume(Unit)
                                    }
                                })
                            }
                            override fun onRegionNotFound() {
                                if (cont.isActive) cont.resume(Unit)
                            }
                            override fun onError(error: String) {
                                if (cont.isActive) cont.resume(Unit)
                            }
                        })
                    }.onFailure {
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        dao.deleteOfflineRegionById(regionId)
    }

    suspend fun executeRegionDownload(
        regionId: Long,
        onForegroundProgress: suspend (title: String, percent: Int) -> Unit
    ): Result<Unit> {
        val initial = dao.getOfflineRegionById(regionId)
            ?: return Result.failure(IllegalStateException("Offline region $regionId not found"))

        // A stale/retried worker must not reopen a region whose tiles are all
        // already cached. MapLibre does not emit a completion callback when an
        // already-complete region is simply activated again.
        if (OfflineDownloadProgress.isCountsComplete(
                completedResources = initial.completedResources,
                requiredResources = initial.requiredResources,
                demTilesDownloaded = initial.demTilesDownloaded,
                demTilesTotal = initial.demTilesTotal
            )
        ) {
            WorkManager.getInstance(appContext).cancelUniqueWork(workName(regionId))
            dao.updateOfflineRegion(initial.copy(status = "COMPLETED", errorMessage = null))
            onForegroundProgress(initial.name, 100)
            return Result.success(Unit)
        }

        dao.updateOfflineRegion(initial.copy(status = "DOWNLOADING", errorMessage = null))
        val box = GeoBoundingBox(initial.minLat, initial.maxLat, initial.minLng, initial.maxLng)

        return try {
            coroutineScope {
                val demDone = AtomicInteger(initial.demTilesDownloaded)
                val demTotal = AtomicInteger(initial.demTilesTotal)
                val demBytes = AtomicLong(0L)
                val completedRes = AtomicLong(initial.completedResources)
                val requiredRes = AtomicLong(initial.requiredResources)
                val mapBytes = AtomicLong(initial.sizeBytes)
                var lastPersistMs = 0L

                suspend fun persistProgress(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    if (!force && now - lastPersistMs < 350L) return
                    lastPersistMs = now
                    val cur = dao.getOfflineRegionById(regionId) ?: return
                    if (cur.status == "PAUSED") return
                    val updated = cur.copy(
                        completedResources = completedRes.get(),
                        requiredResources = requiredRes.get(),
                        sizeBytes = mapBytes.get() + demBytes.get(),
                        demTilesDownloaded = demDone.get(),
                        demTilesTotal = demTotal.get(),
                        status = "DOWNLOADING"
                    )
                    dao.updateOfflineRegion(updated)
                    onForegroundProgress(updated.name, (updated.progressFraction * 100f).toInt().coerceIn(0, 99))
                }

                val demDeferred = async {
                    demDownloader.downloadDemForRegion(box, initial.maxZoom) { done, total, bytes ->
                        demDone.set(done)
                        demTotal.set(total)
                        demBytes.set(bytes)
                        persistProgress(force = done == total)
                    }.also {
                        terrainEngineRef?.notifyExternalDemTilesCached()
                    }
                }

                var lastSnapshot = OfflineDownloadProgress.Snapshot(
                    completedResources = completedRes.get(),
                    requiredResources = requiredRes.get()
                )
                var lastChangeMs = System.currentTimeMillis()
                val watchdog = launch(Dispatchers.Default) {
                    while (isActive) {
                        delay(WATCHDOG_INTERVAL_MS)
                        val snapshot = OfflineDownloadProgress.Snapshot(
                            completedResources = completedRes.get(),
                            requiredResources = requiredRes.get()
                        )
                        if (snapshot != lastSnapshot) {
                            lastSnapshot = snapshot
                            lastChangeMs = System.currentTimeMillis()
                            continue
                        }
                        if (
                            OfflineDownloadProgress.isStalled(
                                before = lastSnapshot,
                                after = snapshot,
                                elapsedMs = System.currentTimeMillis() - lastChangeMs
                            )
                        ) {
                            throw IllegalStateException(
                                "Map tiles did not progress for ${OfflineDownloadProgress.DEFAULT_STALL_THRESHOLD_MS / 1000}s. " +
                                    "Check the connection, then tap Resume."
                            )
                        }
                    }
                }

                val mapResult = downloadMapLibreRegion(
                    entity = initial,
                    onRegionCreated = { mlId ->
                        launch(Dispatchers.IO) {
                            dao.getOfflineRegionById(regionId)?.let { cur ->
                                dao.updateOfflineRegion(cur.copy(maplibreRegionId = mlId))
                            }
                        }
                    },
                    onStatus = { status ->
                        completedRes.set(status.completedResourceCount)
                        requiredRes.set(status.requiredResourceCount)
                        mapBytes.set(status.completedResourceSize)
                        launch(Dispatchers.IO) {
                            persistProgress(force = status.isComplete)
                        }
                    }
                )
                watchdog.cancel()

                val demResult = demDeferred.await()

                val latestRow = dao.getOfflineRegionById(regionId)
                if (latestRow != null) {
                    dao.updateOfflineRegion(
                        latestRow.copy(
                            completedResources = mapResult.completedResourceCount,
                            requiredResources = mapResult.requiredResourceCount,
                            sizeBytes = mapResult.completedResourceSize + demResult.totalBytes,
                            demTilesDownloaded = demResult.downloadedCount,
                            demTilesTotal = demResult.totalCount,
                            status = "COMPLETED",
                            errorMessage = null
                        )
                    )
                }
                onForegroundProgress(initial.name, 100)
                Result.success(Unit)
            }
        } catch (ce: CancellationException) {
            val cur = dao.getOfflineRegionById(regionId)
            if (cur != null && cur.status == "DOWNLOADING") {
                dao.updateOfflineRegion(cur.copy(status = "PAUSED"))
            }
            throw ce
        } catch (e: Exception) {
            val cur = dao.getOfflineRegionById(regionId)
            if (cur != null && cur.status != "PAUSED") {
                dao.updateOfflineRegion(
                    cur.copy(
                        status = "FAILED",
                        errorMessage = e.localizedMessage ?: "Download error"
                    )
                )
            }
            Result.failure(e)
        }
    }

    private suspend fun downloadMapLibreRegion(
        entity: OfflineRegionEntity,
        onRegionCreated: (Long) -> Unit,
        onStatus: (OfflineRegionStatus) -> Unit
    ): OfflineRegionStatus = withContext(Dispatchers.Main) {
        MapLibre.getInstance(appContext)
        MapLibre.setConnected(true)
        val offlineManager = OfflineManager.getInstance(appContext)
        offlineManager.setOfflineMapboxTileCountLimit(25_000L)

        // Offline regions fetch resources through MapLibre's network-only file source,
        // so an asset:// style cannot be fetched during a region download. Seed it
        // into the offline cache first; the map renderer still loads it from assets.
        preloadBundledStyle(offlineManager, entity.styleUrl)

        val region = resolveOrCreateRegion(offlineManager, entity)
        onRegionCreated(region.id)

        suspendCancellableCoroutine { cont ->
            val observer = object : OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status: OfflineRegionStatus) {
                    onStatus(status)
                    if (status.isComplete && cont.isActive) {
                        region.setObserver(null)
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        cont.resume(status)
                    }
                }

                override fun onError(error: OfflineRegionError) {
                    if (cont.isActive) {
                        region.setObserver(null)
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        cont.resumeWithException(IllegalStateException("${error.reason}: ${error.message}"))
                    }
                }

                override fun mapboxTileCountLimitExceeded(limit: Long) {
                    if (cont.isActive) {
                        region.setObserver(null)
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        cont.resumeWithException(IllegalStateException("Tile limit exceeded ($limit)"))
                    }
                }
            }

            cont.invokeOnCancellation {
                runCatching {
                    region.setObserver(null)
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                }
            }

            region.setObserver(observer)
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        }
    }

    private suspend fun preloadBundledStyle(offlineManager: OfflineManager, styleUrl: String) {
        if (!styleUrl.startsWith("asset://")) return
        val assetPath = styleUrl.removePrefix("asset://").trimStart('/')
        if (assetPath.isBlank()) return

        val styleBytes = withContext(Dispatchers.IO) {
            runCatching {
                appContext.assets.open(assetPath).use { it.readBytes() }
            }.getOrElse { error ->
                throw IllegalStateException("Bundled offline style '$assetPath' is missing", error)
            }
        }
        val expiresSec = System.currentTimeMillis() / 1000L + 10L * 365L * 24L * 60L * 60L
        offlineManager.putResourceWithUrl(styleUrl, styleBytes, 0L, expiresSec, null, false)
    }

    private suspend fun resolveOrCreateRegion(
        offlineManager: OfflineManager,
        entity: OfflineRegionEntity
    ): OfflineRegion {
        if (entity.maplibreRegionId > 0L) {
            val existing = suspendCancellableCoroutine<OfflineRegion?> { cont ->
                offlineManager.getOfflineRegion(entity.maplibreRegionId, object : OfflineManager.GetOfflineRegionCallback {
                    override fun onRegion(region: OfflineRegion) {
                        if (cont.isActive) cont.resume(region)
                    }
                    override fun onRegionNotFound() {
                        if (cont.isActive) cont.resume(null)
                    }
                    override fun onError(error: String) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
            }
            if (existing != null) return existing
        }

        val bounds = LatLngBounds.Builder()
            .include(LatLng(entity.minLat, entity.minLng))
            .include(LatLng(entity.maxLat, entity.maxLng))
            .build()

        val definition = OfflineTilePyramidRegionDefinition(
            entity.styleUrl,
            bounds,
            entity.minZoom.toDouble(),
            entity.maxZoom.toDouble(),
            appContext.resources.displayMetrics.density
        )

        val metaJson = JSONObject().apply {
            put("name", entity.name)
            put("localDbId", entity.id)
        }.toString().toByteArray(Charsets.UTF_8)

        return suspendCancellableCoroutine { cont ->
            offlineManager.createOfflineRegion(definition, metaJson, object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    if (cont.isActive) cont.resume(offlineRegion)
                }

                override fun onError(error: String) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException(error))
                }
            })
        }
    }

    private fun enqueueWorker(regionId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
            .setInputData(workDataOf(OfflineDownloadWorker.KEY_REGION_ID to regionId))
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            workName(regionId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun workName(regionId: Long): String = "offline_region_$regionId"

    companion object {
        private const val WATCHDOG_INTERVAL_MS = 15_000L

        @Volatile
        private var INSTANCE: OfflineRegionRepository? = null

        fun getInstance(context: Context): OfflineRegionRepository {
            return INSTANCE ?: synchronized(this) {
                val app = context.applicationContext
                val db = AeroGridDatabase.getInstance(app)
                INSTANCE ?: OfflineRegionRepository(
                    appContext = app,
                    dao = db.droneDao(),
                    demDownloader = DemTileDownloader(app)
                ).also { INSTANCE = it }
            }
        }
    }
}
