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
        CalendarContract.Instances.ALL_DAY,
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * from ~ to 기간의 날짜별 근무 타입.
     * 같은 날 일정이 여러 개면 OFF > DAY > NIGHT 순으로 하나를 고른다.
     */
    fun readTypes(context: Context, from: LocalDate, to: LocalDate): Map<LocalDate, ShiftType> {
        if (!hasPermission(context)) return emptyMap()

        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val result = mutableMapOf<LocalDate, ShiftType>()

        val cursor = CalendarContract.Instances.query(context.contentResolver, PROJECTION, begin, end)
        cursor?.use { c ->
            while (c.moveToNext()) {
                val type = ShiftType.parse(c.getString(0)) ?: continue
                val millis = c.getLong(1)
                val allDay = c.getInt(2) == 1

                // 종일 일정은 UTC 자정으로 저장되어 있으므로 UTC 기준으로 날짜를 읽어야 하루 밀리지 않는다.
                val date = Instant.ofEpochMilli(millis)
                    .atZone(if (allDay) ZoneOffset.UTC else zone)
                    .toLocalDate()

                if (date.isBefore(from) || date.isAfter(to)) continue
                result.merge(date, type) { old, new -> higherPriority(old, new) }
            }
        }
        return result
    }

    private fun higherPriority(a: ShiftType, b: ShiftType): ShiftType =
        when {
            a == ShiftType.OFF || b == ShiftType.OFF -> ShiftType.OFF
            a == ShiftType.DAY || b == ShiftType.DAY -> ShiftType.DAY
            else -> ShiftType.NIGHT
        }
}
