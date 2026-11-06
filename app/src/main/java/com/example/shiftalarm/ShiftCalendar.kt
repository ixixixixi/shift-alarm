package com.example.shiftalarm

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 기기 캘린더(구글/삼성 계정 일정 포함)에서 근무 일정을 읽는다. */
object ShiftCalendar {

    private val PROJECTION = arrayOf(
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.RRULE,   // 반복 일정이면 값이 있다
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * from ~ to 기간의 날짜별 근무 (종류 + 제목 원문).
     * 같은 날 일정이 여러 개면 휴가 > 한 번짜리 일정 > 반복 일정, 그 안에서 DAY > NIGHT > OFF 순으로 하나를 고른다.
     */
    fun readShifts(context: Context, from: LocalDate, to: LocalDate): Map<LocalDate, DayShift> {
        if (!hasPermission(context)) return emptyMap()

        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val result = mutableMapOf<LocalDate, DayShift>()

        val cursor = CalendarContract.Instances.query(context.contentResolver, PROJECTION, begin, end)
        cursor?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0)?.trim() ?: continue
                val type = ShiftType.fromTitle(title) ?: continue
                val beginMillis = c.getLong(1)
                val endMillis = c.getLong(2)
                val allDay = c.getInt(3) == 1
                val recurring = !c.getString(4).isNullOrBlank()

                // 종일 일정은 UTC 자정으로 저장되어 있으므로 UTC 기준으로 날짜를 읽어야 하루 밀리지 않는다.
                val firstDate = Instant.ofEpochMilli(beginMillis)
                    .atZone(if (allDay) ZoneOffset.UTC else zone)
                    .toLocalDate()

                // 여러 날짜에 걸친 종일 일정(예: 11/6~11/7 NIGHT)은 하루하루 각각 근무로 본다.
                // 종일 일정의 END는 마지막 날의 다음 날 자정이므로 그 전날까지가 근무일이다.
                // 시간이 정해진 일정은 시작한 날 하루만 본다 (야간처럼 자정을 넘겨도 하루 근무).
                val lastDate = if (allDay) {
                    Instant.ofEpochMilli(endMillis).atZone(ZoneOffset.UTC).toLocalDate()
                        .minusDays(1)
                        .let { if (it.isBefore(firstDate)) firstDate else it }
                } else {
                    firstDate
                }

                var date = if (firstDate.isBefore(from)) from else firstDate
                val last = if (lastDate.isAfter(to)) to else lastDate
                while (!date.isAfter(last)) {
                    result.merge(date, DayShift(type, title, recurring)) { old, new ->
                        if (priority(new) > priority(old)) new else old
                    }
                    date = date.plusDays(1)
                }
            }
        }
        return result
    }

    /**
     * 같은 날 일정끼리의 우선순위.
     * 1. 휴가가 있으면 무조건 쉬는 날
     * 2. 따로 추가한 한 번짜리 일정이 반복 일정(기본 근무표)보다 우선
     *    - 반복 OFF 날에 DAY만 적으면 → DAY 알람 ("대근" 안 써도 됨)
     *    - 반복 DAY/NIGHT 날에 OFF만 적으면 → 알람 없음 ("휴가" 안 써도 됨)
     * 3. 같은 종류끼리는 DAY > NIGHT > OFF
     */
    private fun priority(shift: DayShift): Int {
        if ("휴가" in shift.title) return 1000
        val base = if (shift.recurring) 0 else 100
        return base + when (shift.type) {
            ShiftType.DAY -> 20
            ShiftType.NIGHT -> 10
            ShiftType.OFF -> 0
        }
    }
}
