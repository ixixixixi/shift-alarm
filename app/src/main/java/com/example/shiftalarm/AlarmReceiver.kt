package com.example.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/** 알람 시각이 되면 호출된다. 달력을 다시 확인하고, 맞을 때만 울린다. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 재부팅 뒤 아직 잠금을 안 푼 상태: 설정·캘린더를 읽을 수 없으니 저장해 둔 이름·소리로 바로 울린다
        if (!BootSnapshot.isUnlocked(context)) {
            if (intent.action != WakeAlarm.ACTION_WAKE && intent.action != AlarmScheduler.ACTION_FIRE &&
                intent.action != DailyAlarms.ACTION_DAILY
            ) return
            val at = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
            if (System.currentTimeMillis() - at > LATE_LIMIT_MS) return
            RingService.start(
                context,
                label = intent.getStringExtra(BootSnapshot.EXTRA_LABEL)?.takeIf { it.isNotBlank() } ?: "알람",
                timeText = at.clock(),
                test = false,
                sound = intent.getStringExtra(BootSnapshot.EXTRA_SOUND).orEmpty(),
            )
            return
        }
        if (intent.action == WakeAlarm.ACTION_WAKE) { onWake(context, intent); return }
        if (intent.action == DailyAlarms.ACTION_DAILY) {
            DailyAlarms.onFire(
                context,
                intent.getIntExtra(DailyAlarms.EXTRA_ID, -1),
                intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L),
                LATE_LIMIT_MS,
            )
            return
        }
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
        WakeAlarm.dismissPreview(context, date)
        ShiftWidget.updateAll(context)

        if (!WakeAlarm.isActive(context, date)) return
        if (System.currentTimeMillis() - scheduledAt > LATE_LIMIT_MS) return

        val shifts = ShiftCalendar.readShifts(context, date.minusDays(1), date)
        val kind = WakeAlarm.kindFor(shifts[date.minusDays(1)], shifts[date]) ?: return

        RingService.start(
            context,
            label = kind.label,
            timeText = scheduledAt.clock(),
            test = false,
            sound = AlarmSettings.soundOf(context, ShiftType.OFF),   // WAKE UP 알람음
        )
    }

    companion object {
        private const val LATE_LIMIT_MS = 5 * 60_000L
    }
}
