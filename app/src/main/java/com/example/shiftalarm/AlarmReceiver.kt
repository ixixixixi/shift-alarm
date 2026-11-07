package com.example.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/** 알람 시각이 되면 호출된다. 달력을 다시 확인하고, 맞을 때만 울린다. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WakeAlarm.ACTION_WAKE) { onWake(context, intent); return }
        if (intent.action != AlarmScheduler.ACTION_FIRE) return

        val date = runCatching {
            LocalDate.parse(intent.getStringExtra(AlarmScheduler.EXTRA_DATE))
        }.getOrNull() ?: return

        val type = runCatching {
            ShiftType.valueOf(intent.getStringExtra(AlarmScheduler.EXTRA_TYPE) ?: "")
        }.getOrNull() ?: return

        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)

        // 울린 알람은 등록 목록에서 빼고, 미리 알림도 지운다
        AlarmStore.remove(context, date)
        PreviewNotifier.dismiss(context, date)
        ShiftWidget.updateAll(context)

        // 건너뛰기한 날이면 울리지 않는다
        if (SkipStore.isSkipped(context, date)) return

        // 알람 설정에서 이 종류를 껐으면 울리지 않는다
        if (!AlarmSettings.isEnabled(context, type)) return

        // 예정 시각보다 5분 넘게 늦게 도착했으면 울리지 않는다 (폰이 꺼져 있었던 경우 등)
        if (System.currentTimeMillis() - scheduledAt > LATE_LIMIT_MS) return

        // 울리기 직전에 달력을 다시 확인: 그사이 OFF로 바뀌었거나 일정이 사라졌으면 울리지 않는다
        val current = ShiftCalendar.readShifts(context, date, date)[date] ?: return
        if (current.type != type) return

        RingService.start(
            context,
            label = current.title,
            timeText = scheduledAt.clock(),
            test = false,
            sound = AlarmSettings.soundOf(context, type),
        )
    }

    /** 야간 뒤 기상 알람. 울리기 직전에 어제·오늘 근무를 다시 확인한다. */
    private fun onWake(context: Context, intent: Intent) {
        val date = runCatching { LocalDate.parse(intent.getStringExtra(WakeAlarm.EXTRA_DATE)) }.getOrNull() ?: return
        val scheduledAt = intent.getLongExtra(WakeAlarm.EXTRA_SCHEDULED_AT, 0L)
        WakeAlarm.forget(context, date)
        ShiftWidget.updateAll(context)

        if (WakeAlarm.isSkipped(context, date)) return
        if (!AlarmSettings.wakeEnabled(context)) return
        if (System.currentTimeMillis() - scheduledAt > LATE_LIMIT_MS) return

        val shifts = ShiftCalendar.readShifts(context, date.minusDays(1), date)
        val kind = WakeAlarm.kindFor(shifts[date.minusDays(1)], shifts[date]) ?: return

        RingService.start(
            context,
            label = kind.label,
            timeText = scheduledAt.clock(),
            test = false,
            sound = AlarmSettings.soundOf(context, ShiftType.NIGHT),
        )
    }

    companion object {
        private const val LATE_LIMIT_MS = 5 * 60_000L
    }
}
