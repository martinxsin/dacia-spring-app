package cz.daciaspring.app.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.daciaspring.app.SpringApp
import java.util.concurrent.TimeUnit

class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as SpringApp
        if (app.container.rateLimitGuard.isBlocked()) {
            // Respect rate-limit circuit breaker silently without hitting Dacia servers.
            return Result.success()
        }

        val repo = app.container.vehicleRepository
        val boundVins = WidgetPrefs.getAllBoundVins(applicationContext).toMutableSet()
        if (boundVins.isEmpty()) {
            // Do not poll if user hasn't placed/bound any widget.
            return Result.success()
        }

        for (vin in boundVins) {
            if (app.container.rateLimitGuard.isBlocked()) break
            // Lean 1-request battery-status fetch instead of 6 endpoints.
            runCatching { repo.refreshBatteryOnly(vin) }
        }
        SpringWidget.updateAllWidgets(applicationContext)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "spring_widget_periodic_refresh"

        fun schedule(context: Context, intervalMinutes: Int, replaceExisting: Boolean = true) {
            val wm = WorkManager.getInstance(context)
            if (intervalMinutes <= 0) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val safeInterval = intervalMinutes.coerceAtLeast(15).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(safeInterval, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                WORK_NAME,
                if (replaceExisting) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
