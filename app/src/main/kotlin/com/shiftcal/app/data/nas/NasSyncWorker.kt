package com.shiftcal.app.data.nas

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shiftcal.app.ShiftCalApplication
import java.util.concurrent.TimeUnit

class NasSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ShiftCalApplication ?: return Result.success()
        val prefs = app.preferencesRepository.currentPreferences()
        if (!prefs.isNasConfigured || !prefs.nasAutoSync) {
            return Result.success()
        }
        // Silently sync when NAS is reachable; remain offline gracefully when away from LAN
        app.repository.syncWithNas()
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "calendars_nas_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "calendars_nas_immediate_sync"

        fun ensurePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<NasSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }

        fun enqueueImmediateSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<NasSyncWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                req,
            )
        }
    }
}
