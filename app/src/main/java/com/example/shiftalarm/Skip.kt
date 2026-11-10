package com.example.shiftalarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.time.LocalDate

/** 사용자가 "이번 알람 건너뛰기"를 누른 날짜. 동기화가 그날 알람을 다시 걸지 않게 기억한다. */
object SkipStore {
    private const val PREFS = "skipped_dates"
    private const val KEY = "dates"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): Set<LocalDate> =
        prefs(context).getStringSet(KEY, emptySet()).orEmpty()
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
            .toSet()

    fun isSkipped(context: Context, date: LocalDate) = date in all(context)

    @Synchronized
    fun add(context: Context, date: LocalDate) = write(context, all(context) + date)

    @Synchronized
    fun remove(context: Context, date: LocalDate) = write(context, all(context) - date)

    private fun write(context: Context, dates: Set<LocalDate>) {
        val today = LocalDate.now()
        val keep = dates.filter { !it.isBefore(today) }.map { it.toString() }.toSet()   // 지난 날짜는 버린다
        prefs(context).edit().putStringSet(KEY, keep).apply()
    }
}

/** 건너뛰기 / 다시 켜기 */
object AlarmSkip {
    /** 그날 알람 하나만 끈다. 다음 근무일 알람은 그대로. */
    fun skip(context: Context, date: LocalDate) {
        val alarm = AlarmStore.all(context)[date]
        SkipStore.add(context, date)
        if (alarm != null) AlarmScheduler.cancel(context, date, alarm.type)
        PreviewNotifier.dismiss(context, date)
        SyncLog.add(context, date, "${alarm?.title ?: "근무"} → 이번 알람 건너뜀")
        BootSnapshot.save(context)
        ShiftWidget.updateAll(context)
    }

    /** 건너뛰기를 취소하고 알람을 다시 건다. 백그라운드 스레드에서 부른다. */
    fun unskip(context: Context, date: LocalDate) {
        SkipStore.remove(context, date)
        SyncLog.add(context, date, "건너뛰기 취소 → 알람 다시 켬")
        ShiftSync.sync(context)
    }
}

/** 알람 20분 전 "곧 울릴 알람" 알림. "지금 끄기"를 누르면 그날 알람을 건너뛴다. */
object PreviewNotifier {
    const val PREVIEW_MS = 20 * 60_000L       // 알람 20분 전
    private const val CHANNEL_ID = "shift_preview"

    private fun notificationId(date: LocalDate) =
        2_000_000 + date.year % 100 * 10000 + date.monthValue * 100 + date.dayOfMonth

    fun show(context: Context, alarm: StoredAlarm) {
        if (SkipStore.isSkipped(context, alarm.date)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "곧 울릴 알람", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "알람 20분 전에 미리 알려 주고, 먼저 일어났으면 끌 수 있게 해요"
                setSound(null, null)
            },
        )
        val skip = PendingIntent.getBroadcast(
            context,
            notificationId(alarm.date),
            Intent(context, SkipReceiver::class.java)
                .setAction(SkipReceiver.ACTION_SKIP)
                .putExtra(SkipReceiver.EXTRA_DATE, alarm.date.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            context,
            notificationId(alarm.date),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("곧 알람이 울려요 · ${alarm.title}")
            .setContentText("${alarm.date.md()} ${alarm.time.hm()}에 울려요. 먼저 일어났다면 지금 꺼 두세요.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${alarm.date.md()} ${alarm.time.hm()}에 울려요. 먼저 일어났다면 지금 꺼 두세요."),
            )
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .addAction(0, "지금 끄기", skip)
            .build()
        runCatching { nm.notify(notificationId(alarm.date), n) }
    }

    fun dismiss(context: Context, date: LocalDate) {
        runCatching {
            context.getSystemService(NotificationManager::class.java).cancel(notificationId(date))
        }
    }
}

/** 미리 알림 시각에 불린다 */
class PreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PREVIEW) return
        val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull() ?: return
        val alarm = AlarmStore.all(context)[date] ?: return
        val left = alarm.triggerMillis - System.currentTimeMillis()
        if (left <= 0) return
        // 예전 버전(1시간 전)으로 걸어 둔 미리 알림이면 20분 전으로 다시 건다
        if (left > PreviewNotifier.PREVIEW_MS + 60_000L) {
            AlarmScheduler.schedulePreview(context, alarm)
            return
        }
        PreviewNotifier.show(context, alarm)
    }

    companion object {
        const val ACTION_PREVIEW = "com.example.shiftalarm.PREVIEW"
        const val EXTRA_DATE = "date"
    }
}

/** 알림의 "지금 끄기" */
class SkipReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SKIP) return
        val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull() ?: return
        AlarmSkip.skip(context, date)
    }

    companion object {
        const val ACTION_SKIP = "com.example.shiftalarm.SKIP"
        const val EXTRA_DATE = "date"
    }
}
