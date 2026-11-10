package com.example.shiftalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 알람 등록/취소/등록 여부 확인을 담당한다. */
object AlarmScheduler {
    const val ACTION_FIRE = "com.example.shiftalarm.ACTION_FIRE"
    const val EXTRA_DATE = "date"
    const val EXTRA_TYPE = "type"
    const val EXTRA_SCHEDULED_AT = "scheduledAt"

    private fun alarmManager(context: Context) =
        context.getSystemService(AlarmManager::class.java)

    /** 날짜+종류로 고유 requestCode를 만든다. 같은 알람을 찾아 취소하거나 덮어쓸 때 쓴다. */
    private fun requestCode(date: LocalDate, type: ShiftType): Int =
        (date.year * 10000 + date.monthValue * 100 + date.dayOfMonth) * 10 + type.ordinal

    /** label·sound는 재부팅 직후 잠금 해제 전(캘린더·설정을 못 읽을 때) 울릴 때 쓴다 */
    private fun firePendingIntent(
        context: Context,
        date: LocalDate,
        type: ShiftType,
        scheduledAt: Long,
        flags: Int,
        label: String = "",
        sound: String = "",
    ): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .putExtra(EXTRA_DATE, date.toString())
            .putExtra(EXTRA_TYPE, type.name)
            .putExtra(EXTRA_SCHEDULED_AT, scheduledAt)
            .putExtra(BootSnapshot.EXTRA_LABEL, label)
            .putExtra(BootSnapshot.EXTRA_SOUND, sound)
        return PendingIntent.getBroadcast(context, requestCode(date, type), intent, flags)
    }

    fun triggerMillis(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 알람 등록. 이미 지난 시각이면 등록하지 않고 false를 돌려준다. */
    fun schedule(context: Context, date: LocalDate, shift: DayShift): Boolean {
        val time = AlarmSettings.timeOf(context, shift.type) ?: return false
        val trigger = triggerMillis(date, time)
        if (trigger <= System.currentTimeMillis()) return false

        val fire = firePendingIntent(
            context, date, shift.type, trigger,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            label = shift.title, sound = AlarmSettings.soundOf(context, shift.type),
        ) ?: return false

        val showIntent = PendingIntent.getActivity(
            context,
            requestCode(date, shift.type),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

        // setAlarmClock: 시계 앱 알람과 같은 등급으로 취급되어 Doze 중에도 정시에 울린다.
        alarmManager(context).setAlarmClock(AlarmManager.AlarmClockInfo(trigger, showIntent), fire)
        val stored = StoredAlarm(date, shift.type, shift.title, time)
        AlarmStore.put(context, stored)
        schedulePreview(context, stored)
        return true
    }

    /** 재부팅 직후 잠금 해제 전: 저장해 둔 목록으로 알람만 다시 건다 (설정·캘린더를 읽지 않는다) */
    fun scheduleLocked(context: Context, date: LocalDate, type: ShiftType, at: Long, label: String, sound: String) {
        val fire = firePendingIntent(
            context, date, type, at,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            label = label, sound = sound,
        ) ?: return
        val show = PendingIntent.getActivity(
            context, requestCode(date, type), Intent(context, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(context).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
    }

    private fun previewPendingIntent(context: Context, date: LocalDate, type: ShiftType, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            requestCode(date, type) + 5,   // 알람 requestCode(끝자리 0~2)와 겹치지 않게
            Intent(context, PreviewReceiver::class.java)
                .setAction(PreviewReceiver.ACTION_PREVIEW)
                .putExtra(PreviewReceiver.EXTRA_DATE, date.toString()),
            flags,
        )

    /** 알람 1시간 전에 "곧 울릴 알람" 알림을 띄우도록 예약한다. 이미 1시간 안이면 바로 띄운다. */
    private fun schedulePreview(context: Context, alarm: StoredAlarm) {
        val at = alarm.triggerMillis - PreviewNotifier.PREVIEW_MS
        if (at <= System.currentTimeMillis()) {
            PreviewNotifier.show(context, alarm)
            return
        }
        val pi = previewPendingIntent(
            context, alarm.date, alarm.type,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        val am = alarmManager(context)
        runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            .onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } }
    }

    /** 이 날짜·종류의 알람이 AlarmManager에 실제로 걸려 있는지 확인한다. */
    fun isRegistered(context: Context, date: LocalDate, type: ShiftType): Boolean =
        firePendingIntent(
            context, date, type, 0L,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) != null

    /** 등록된 알람 취소 (OFF로 바뀌었거나 일정이 사라진 날). */
    fun cancel(context: Context, date: LocalDate, type: ShiftType) {
        firePendingIntent(
            context, date, type, 0L,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { pi ->
            alarmManager(context).cancel(pi)
            pi.cancel()
        }
        previewPendingIntent(
            context, date, type,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { pi ->
            alarmManager(context).cancel(pi)
            pi.cancel()
        }
        PreviewNotifier.dismiss(context, date)
        AlarmStore.remove(context, date)
    }
}
