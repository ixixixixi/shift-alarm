package com.example.shiftalarm

import android.content.Context
import java.time.LocalTime

/** 주간/야간 알람 시간을 저장한다. 기본값은 05:30 / 17:30. */
object AlarmSettings {
    private const val PREFS = "alarm_settings"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun timeOf(context: Context, type: ShiftType): LocalTime? {
        val p = prefs(context)
        return when (type) {
            ShiftType.DAY -> LocalTime.of(p.getInt("day_h", 5), p.getInt("day_m", 30))
            ShiftType.NIGHT -> LocalTime.of(p.getInt("night_h", 17), p.getInt("night_m", 30))
            ShiftType.OFF -> null
        }
    }

    fun save(context: Context, type: ShiftType, time: LocalTime) {
        val prefix = if (type == ShiftType.DAY) "day" else "night"
        prefs(context).edit()
            .putInt("${prefix}_h", time.hour)
            .putInt("${prefix}_m", time.minute)
            .apply()
    }
}
