package com.example.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

/** 알람 시각이 되면 호출된다. 달력을 다시 확인하고, 맞을 때만 울린다. 모든 종료 경로에 발화 기록을 남긴다. */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 재부팅 뒤 아직 잠금을 안 푼 상태: 설정·캘린더를 읽을 수 없으니 저장해 둔 이름·소리로 바로 울린다
        if (!BootSnapshot.isUnlocked(context)) {
            if (intent.action != WakeAlarm.ACTION_WAKE && intent.action != AlarmScheduler.ACTION_FIRE &&
                intent.action != DailyAlarms.ACTION_DAILY
            ) return
            val at = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
            val key = lockedKey(intent)
            if (System.currentTimeMillis() - at > LATE_LIMIT_MS) {
                RingLog.record(context, key, at, RingLog.LATE)
                return
            }
            RingLog.record(context, key, at, RingLog.RANG)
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
        val key = "$date/${type.name}"
        val storedLabel = intent.getStringExtra(BootSnapshot.EXTRA_LABEL)?.takeIf { it.isNotBlank() }

        // 울린 알람은 등록 목록에서 빼고, 미리 알림도 지운다
        AlarmStore.remove(context, date)
        PreviewNotifier.dismiss(context, date)
        ShiftWidget.updateAll(context)

        // 건너뛰기한 날이면 울리지 않는다
        if (SkipStore.isSkipped(context, date)) {
            RingLog.record(context, key, scheduledAt, RingLog.SKIPPED)
            return
        }

        // 알람 설정에서 이 종류를 껐으면 울리지 않는다
        if (!AlarmSettings.isEnabled(context, type)) {
            RingLog.record(context, key, scheduledAt, RingLog.DISABLED)
            return
        }

        // 예정 시각보다 5분 넘게 늦게 도착했으면 울리지 않는다 (폰이 꺼져 있었던 경우 등)
        if (System.currentTimeMillis() - scheduledAt > LATE_LIMIT_MS) {
            RingLog.record(context, key, scheduledAt, RingLog.LATE)
            SyncLog.add(context, date, "${storedLabel ?: "알람"} → 너무 늦게 도착해 울리지 않음")
            return
        }

        // 울리기 직전에 달력을 다시 확인: 그사이 OFF로 바뀌었거나 일정이 사라졌으면 울리지 않는다.
        // 단, 앞뒤 하루까지 통째로 비어 있으면 동기화 중 읽기 실패로 보고 저장해 둔 이름으로 울린다(fail-open).
        // 예전에는 이 읽기가 비면 아무 기록 없이 그냥 안 울렸다.
        val window = ShiftCalendar.readShifts(context, date.minusDays(1), date.plusDays(1))
        val current = window[date]
        if (current != null && current.type != type) {
            RingLog.record(context, key, scheduledAt, RingLog.CAL_CHANGED)
            SyncLog.add(context, date, "${storedLabel ?: "알람"} → 일정이 ${current.title}로 바뀌어 울리지 않음")
            return
        }
        if (current == null && window.isNotEmpty()) {
            RingLog.record(context, key, scheduledAt, RingLog.CAL_CHANGED)
            SyncLog.add(context, date, "${storedLabel ?: "알람"} → 일정이 사라져 울리지 않음")
            return
        }
        if (current == null) {
            RingLog.record(context, key, scheduledAt, RingLog.CAL_EMPTY)
            SyncLog.add(context, date, "${storedLabel ?: "알람"} → 캘린더를 읽지 못해 저장된 이름으로 울림")
            RingService.start(
                context,
                label = storedLabel ?: "알람",
                timeText = scheduledAt.clock(),
                test = false,
                sound = AlarmSettings.soundOf(context, type),
            )
            return
        }

        RingLog.record(context, key, scheduledAt, RingLog.RANG)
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
        val key = "$date/WAKE"
        WakeAlarm.forget(context, date)
        WakeAlarm.dismissPreview(context, date)
        ShiftWidget.updateAll(context)

        if (!WakeAlarm.isActive(context, date)) {
            RingLog.record(context, key, scheduledAt, RingLog.DISABLED)
            return
        }
        if (System.currentTimeMillis() - scheduledAt > LATE_LIMIT_MS) {
            RingLog.record(context, key, scheduledAt, RingLog.LATE)
            SyncLog.add(context, date, "야간 후 기상 → 너무 늦게 도착해 울리지 않음")
            return
        }

        val shifts = ShiftCalendar.readShifts(context, date.minusDays(1), date)
        val kind = WakeAlarm.kindFor(shifts[date.minusDays(1)], shifts[date])
        if (kind == null) {
            if (shifts.isEmpty()) {
                // 어제·오늘이 통째로 비었으면 읽기 실패로 보고 저장해 둔 이름으로 울린다(fail-open)
                RingLog.record(context, key, scheduledAt, RingLog.CAL_EMPTY)
                SyncLog.add(context, date, "야간 후 기상 → 캘린더를 읽지 못해 저장된 이름으로 울림")
                RingService.start(
                    context,
                    label = intent.getStringExtra(BootSnapshot.EXTRA_LABEL)?.takeIf { it.isNotBlank() } ?: "야간 후 기상",
                    timeText = scheduledAt.clock(),
                    test = false,
                    sound = AlarmSettings.soundOf(context, ShiftType.OFF),   // WAKE UP 알람음
                )
            } else {
                RingLog.record(context, key, scheduledAt, RingLog.CAL_CHANGED)
                SyncLog.add(context, date, "야간 후 기상 → 근무가 바뀌어 울리지 않음")
            }
            return
        }

        RingLog.record(context, key, scheduledAt, RingLog.RANG)
        RingService.start(
            context,
            label = kind.label,
            timeText = scheduledAt.clock(),
            test = false,
            sound = AlarmSettings.soundOf(context, ShiftType.OFF),   // WAKE UP 알람음
        )
    }

    /** 잠금 상태 경로용 기록 키. extras가 온전하지 않으면 LOCKED로 남긴다. */
    private fun lockedKey(intent: Intent): String {
        val date = intent.getStringExtra(AlarmScheduler.EXTRA_DATE) ?: return "LOCKED"
        return when (intent.action) {
            WakeAlarm.ACTION_WAKE -> "$date/WAKE"
            AlarmScheduler.ACTION_FIRE ->
                "$date/${intent.getStringExtra(AlarmScheduler.EXTRA_TYPE) ?: "?"}"
            else -> "$date/LOCKED"
        }
    }

    companion object {
        private const val LATE_LIMIT_MS = 5 * 60_000L
    }
}
