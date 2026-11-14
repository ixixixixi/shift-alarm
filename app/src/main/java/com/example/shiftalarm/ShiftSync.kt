package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate

/** 달력과 등록된 알람을 맞춘다. 앱 실행, 수동 동기화, 부팅, 하루 한 번 주기 작업에서 호출. */
object ShiftSync {
    const val DAYS_AHEAD = 30L

    // 화면 열기, 버튼, 백그라운드 작업이 동시에 불러도 한 번에 하나만 돌게 한다.
    // 잠금이 없으면 서로 "아직 등록 안 됨"으로 보고 같은 알람을 중복 등록한다.
    @Synchronized
    fun sync(context: Context) {
        try {
            syncInner(context)
        } finally {
            runCatching { DailyAlarms.syncAll(context) }   // 일상 알람도 다시 확인 (캘린더와 무관)
            BootSnapshot.save(context)       // 재부팅 대비 목록
            ShiftWidget.updateAll(context)   // 홈 화면 위젯도 같이 갱신
        }
    }

    private fun syncInner(context: Context) {
        SyncLog.prune(context)   // 지난 날짜 기록 지우기
        // 권한이 없으면 달력을 읽을 수 없으므로 기존 알람을 건드리지 않는다.
        if (!ShiftCalendar.hasPermission(context)) return

        val today = LocalDate.now()
        // 어제 근무까지 읽어 둔다 (어제가 NIGHT면 오늘 낮에 기상 알람)
        val withYesterday = ShiftCalendar.readShifts(context, today.minusDays(1), today.plusDays(DAYS_AHEAD))
        // 달력 읽기가 통째로 비어 돌아오면(캘린더 앱이 아직 준비 안 된 순간 등) 기존 알람을 건드리지 않는다.
        // 방금 앱을 켠 직후의 첫 읽기가 비는 일이 있는데, 그대로 동기화하면 멀쩡한 알람이 지워져 버린다.
        if (withYesterday.isEmpty() && AlarmStore.all(context).isNotEmpty()) return
        val wanted = withYesterday.filterKeys { !it.isBefore(today) }
        val stored = AlarmStore.all(context)
        val now = System.currentTimeMillis()

        // 1) 원하지 않는 알람 취소: 일정이 사라졌거나, OFF로 바뀌었거나, 종류가 바뀐 날
        for ((date, alarm) in stored) {
            // 알람 설정에서 끈 종류(전체 / DAY / NIGHT)는 날짜와 상관없이 모두 지운다
            if (!AlarmSettings.isEnabled(context, alarm.type)) {
                AlarmScheduler.cancel(context, date, alarm.type)
                SyncLog.add(context, date, "${alarm.title} → 알람 꺼짐 (설정)")
                continue
            }
            // 조회 범위 밖(8일 이후)의 알람은 달력을 읽지 않았으므로 건드리지 않는다
            if (date.isAfter(today.plusDays(DAYS_AHEAD))) continue
            val shift = wanted[date]
            if (shift?.type == alarm.type) continue
            // 그날 일정이 안 읽혔고 앞뒤 날도 안 읽혔으면 일정이 사라진 게 아니라 읽기가 끊긴 것으로 보고 지우지 않는다
            if (shift == null && !withYesterday.containsKey(date.minusDays(1)) &&
                !withYesterday.containsKey(date.plusDays(1))
            ) continue
            AlarmScheduler.cancel(context, date, alarm.type)
            SyncLog.add(context, date, "${shift?.title ?: "일정 없음"} → 알람 제거")
        }

        // 2) 필요한 알람 등록. 같은 종류·같은 시각으로 이미 등록된 날은 건너뛴다.
        //    알람 시간 설정이 바뀌었으면 이미 등록된 알람도 새 시간으로 다시 건다.
        for ((date, shift) in wanted) {
            if (shift.type == ShiftType.OFF) {
                // 기록이 없는 날은 현재 상태를 한 줄 남겨, 로그에 날짜가 빠짐없이 보이게 한다
                if (!SyncLog.hasEntry(context, date)) SyncLog.add(context, date, "${shift.title} → 알람 없음")
                continue
            }
            // 알람 설정에서 끈 종류는 걸지 않는다
            if (!AlarmSettings.isEnabled(context, shift.type)) continue
            // 사용자가 건너뛰기한 날은 알람을 걸지 않는다 (남아 있으면 지운다)
            if (SkipStore.isSkipped(context, date)) {
                stored[date]?.let { AlarmScheduler.cancel(context, date, it.type) }
                continue
            }
            val time = AlarmSettings.timeOf(context, shift.type) ?: continue
            val alarm = stored[date]
            // 저장 목록에 있어도 시스템에서 지워졌으면(강제 종료 등) 다시 건다
            if (alarm != null && alarm.type == shift.type && alarm.time == time &&
                AlarmScheduler.isRegistered(context, date, shift.type)
            ) {
                if (alarm.title != shift.title) AlarmStore.put(context, alarm.copy(title = shift.title))
                if (!SyncLog.hasEntry(context, date)) {
                    SyncLog.add(context, date, "${shift.title} → ${alarm.time.hm()} 등록됨")
                }
                continue
            }

            // 시간 설정이 바뀐 알람: 예전 시각 알람을 지우고 새 시각으로 다시 건다
            val changedFrom = alarm?.takeIf { it.type == shift.type }?.time
            if (changedFrom != null) AlarmScheduler.cancel(context, date, shift.type)

            if (AlarmScheduler.triggerMillis(date, time) <= now) {
                if (changedFrom != null) {
                    SyncLog.add(context, date, "${shift.title} → 새 시각 ${time.hm()}이 이미 지나 알람 없음")
                }
                continue
            }

            val ok = AlarmScheduler.schedule(context, date, shift)
            val msg = when {
                !ok -> "${shift.title} → 등록 실패"
                changedFrom != null -> "${shift.title} → ${changedFrom.hm()}에서 ${time.hm()}로 변경"
                else -> "${shift.title} → ${time.hm()} 등록"
            }
            SyncLog.add(context, date, msg)
        }

        // 3) 야간 뒤 기상 알람
        WakeAlarm.sync(context, withYesterday, today, today.plusDays(DAYS_AHEAD))
    }
}
