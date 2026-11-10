package com.example.shiftalarm

import android.content.Context
import android.provider.CalendarContract
import androidx.work.Constraints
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
        // 캘린더 변경으로 깨어난 경우: 다음 변경을 다시 기다린다 (변경 감지는 한 번 쓰면 끝나므로)
        if (tags.contains(TAG_CALENDAR)) watchCalendar(applicationContext, afterRun = true)
        return Result.success()
    }

    companion object {
        private const val TAG_CALENDAR = "calendar_changed"

        /**
         * 캘린더 일정이 바뀌면 (앱을 안 열어도) 바로 동기화한다.
         * 바뀐 뒤 10초~1분 사이에 모아서 한 번 돈다.
         * afterRun: 동기화가 끝난 직후 다음 감지를 거는 경우 (지금 도는 작업 뒤에 붙인다)
         */
        fun watchCalendar(context: Context, afterRun: Boolean = false) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(CalendarContract.Events.CONTENT_URI, true)
                .addContentUriTrigger(CalendarContract.Instances.CONTENT_URI, true)
                .setTriggerContentUpdateDelay(10, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(60, TimeUnit.SECONDS)
                .build()
            val request = OneTimeWorkRequestBuilder<ShiftSyncWorker>()
                .setConstraints(constraints)
                .addTag(TAG_CALENDAR)
                .build()
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    "shift_sync_calendar",
                    if (afterRun) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                    request,
                )
            }
        }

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
