package com.staticradio.app.data.discovery

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.staticradio.app.StaticRadioApp
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Weekly background run of the saved auto-add configuration. */
class AutoDiscoveryWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as StaticRadioApp
        val settings = app.settingsRepository
        if (!settings.discoveryAutoEnabled.first()) return Result.success()

        val config = settings.discoveryConfig.first()
        if (config.isEmpty) return Result.success()

        val result = try {
            StationDiscovery(app.database.stationDao()).run(config, settings.deletedBlocklist.first())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

        if (result == null || (result.added == 0 && result.failedRequests > 0)) {
            // Network trouble — let WorkManager back off and retry a few times.
            return if (runAttemptCount < 3) Result.retry() else Result.success()
        }
        settings.setDiscoveryLastRun(System.currentTimeMillis(), result.added)
        return Result.success()
    }
}

object AutoDiscoveryScheduler {
    private const val WORK_NAME = "auto_discovery_weekly"

    fun setEnabled(context: Context, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoDiscoveryWorker>(7, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
