package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate

/** 달력과 등록된 알람을 맞춘다. 앱 실행, 수동 동기화, 부팅, 하루 한 번 주기 작업에서 호출. */
object ShiftSync {
    private const val DAYS_AHEAD = 30L

    fun sync(context: Context) {
        // 권한이 없으면 달력을 읽을 수 없으므로 기존 알람을 건드리지 않는다.
        if (!ShiftCalendar.hasPermission(context)) return

        val today = LocalDate.now()
        val wanted = ShiftCalendar.readTypes(context, today, today.plusDays(DAYS_AHEAD))
        val stored = AlarmStore.all(context)

        // 1) 원하지 않는 알람 취소: 일정이 사라졌거나, OFF로 바뀌었거나, 종류가 바뀐 날
        for ((date, storedType) in stored) {
            if (wanted[date] != storedType) {
                AlarmScheduler.cancel(context, date, storedType)
            }
        }

        // 2) 필요한 알람 등록 (같은 종류로 이미 등록된 날은 건너뜀)
        for ((date, type) in wanted) {
            if (type == ShiftType.OFF) continue
            if (stored[date] == type) continue
            AlarmScheduler.schedule(context, date, type)
        }
    }
}
