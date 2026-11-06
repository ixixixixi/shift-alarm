package com.example.shiftalarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * 다시 울림. "5분 뒤 다시"를 누르거나, 아무도 끄지 않고 30초가 지나면 5분 뒤 다시 울린다.
 * 자동 다시 울림은 최대 3번. "알람 끄기"를 누르면 남은 다시 울림도 취소된다.
 */
object Snooze {
    const val INTERVAL_MS = 5 * 60_000L
    const val MAX_AUTO = 3
    const val EXTRA_COUNT = "snoozeCount"
    private const val REQUEST_CODE = 4343
    private const val NOTIFICATION_ID = 3001
    private const val CHANNEL_ID = "shift_snooze"

    private fun ringIntent(context: Context, label: String, timeText: String, sound: String, count: Int): Intent =
        RingService.intentFor(context, label, timeText, test = false, sound = sound).putExtra(EXTRA_COUNT, count)

    /** count: 이번이 몇 번째 다시 울림인지 (1부터) */
    fun schedule(context: Context, label: String, timeText: String, sound: String, count: Int, auto: Boolean) {
        val trigger = System.currentTimeMillis() + INTERVAL_MS
        val fire = PendingIntent.getForegroundService(
            context,
            REQUEST_CODE,
            ringIntent(context, label, timeText, sound, count),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getActivity(
            context,
            REQUEST_CODE + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(AlarmManager::class.java)
            .setAlarmClock(AlarmManager.AlarmClockInfo(trigger, show), fire)
        notify(context, label, trigger, count, auto)
    }

    /** 걸려 있는 다시 울림을 지운다 */
    fun cancel(context: Context) {
        PendingIntent.getForegroundService(
            context,
            REQUEST_CODE,
            ringIntent(context, "", "", "", 0),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { pi ->
            context.getSystemService(AlarmManager::class.java).cancel(pi)
            pi.cancel()
        }
        dismiss(context)
    }

    fun dismiss(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
    }

    private fun notify(context: Context, label: String, trigger: Long, count: Int, auto: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "다시 울림", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
            },
        )
        val cancel = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, SnoozeCancelReceiver::class.java).setAction(SnoozeCancelReceiver.ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (auto) "알람을 끄지 않으셨어요 · $label" else "다시 울림 · $label"
        val text = "${trigger.clock()}에 다시 울려요" + if (auto) " (자동 $count/$MAX_AUTO)" else ""
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "다시 울림 취소", cancel)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }
    }
}

/** 알림의 "다시 울림 취소" */
class SnoozeCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION) Snooze.cancel(context)
    }

    companion object {
        const val ACTION = "com.example.shiftalarm.CANCEL_SNOOZE"
    }
}
