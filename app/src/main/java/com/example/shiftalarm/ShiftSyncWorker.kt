package com.example.shiftalarm

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class ShiftSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        ShiftSync.sync(applicationContext)
        return Result.success()
    }

    companion object {
        /** 하루 한 번 자동 동기화 등록 (이미 있으면 유지) */
        fun enqueuePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<ShiftSyncWorker>(1, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "shift_sync_daily",
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** 지금 바로 한 번 동기화 */
        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<ShiftSyncWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "shift_sync_now",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
