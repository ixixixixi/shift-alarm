package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate

/** 시스템에 실제로 등록해 둔 알람 목록 (날짜 -> 근무 타입). 취소와 중복 방지에 쓴다. */
object AlarmStore {
    private const val PREFS = "scheduled_alarms"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): Map<LocalDate, ShiftType> =
        prefs(context).all.mapNotNull { (key, value) ->
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            val type = runCatching { ShiftType.valueOf(value as String) }.getOrNull()
                ?: return@mapNotNull null
            date to type
        }.toMap()

    fun put(context: Context, date: LocalDate, type: ShiftType) {
        prefs(context).edit().putString(date.toString(), type.name).apply()
    }

    fun remove(context: Context, date: LocalDate) {
        prefs(context).edit().remove(date.toString()).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
