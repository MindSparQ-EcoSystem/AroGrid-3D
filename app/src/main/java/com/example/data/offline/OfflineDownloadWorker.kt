package com.example.data.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters

class OfflineDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val regionId = inputData.getLong(KEY_REGION_ID, -1L)
        if (regionId <= 0L) return Result.failure()

        ensureChannel()
        runCatching { setForeground(buildForegroundInfo(regionId, "Preparing offline map...", 0)) }

        val repository = OfflineRegionRepository.getInstance(applicationContext)
        val result = repository.executeRegionDownload(regionId) { title, percent ->
            runCatching { setForeground(buildForegroundInfo(regionId, title, percent)) }
        }

        return when {
            result.isSuccess -> Result.success()
            runAttemptCount >= MAX_RETRY_ATTEMPTS -> Result.failure()
            else -> Result.retry()
        }
    }

    private fun buildForegroundInfo(regionId: Long, title: String, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("AeroGrid 3D Offline Map")
            .setContentText("$title ($percent%)")
            .setOngoing(percent < 100)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), percent == 0)
            .build()

        val notifId = (NOTIF_BASE_ID + (regionId % 1000L)).toInt()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Map Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Downloads MapLibre offline areas and Copernicus DEM elevation tiles"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_REGION_ID = "region_id"
        private const val MAX_RETRY_ATTEMPTS = 1
        private const val CHANNEL_ID = "aerogrid_offline_downloads"
        private const val NOTIF_BASE_ID = 4200
    }
}
