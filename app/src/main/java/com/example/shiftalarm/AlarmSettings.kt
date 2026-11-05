package com.example.shiftalarm

import android.content.Context
import java.time.LocalTime

/** DAY / NIGHT 알람 시간을 저장한다. 기본값은 05:30 / 17:30. 앱을 다시 켜도 유지된다. */
object AlarmSettings {
    private const val PREFS = "alarm_settings"
    private val DEFAULT_DAY: LocalTime = LocalTime.of(5, 30)
    private val DEFAULT_NIGHT: LocalTime = LocalTime.of(17, 30)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun dayTime(context: Context): LocalTime = read(context, "day", DEFAULT_DAY)

    fun nightTime(context: Context): LocalTime = read(context, "night", DEFAULT_NIGHT)

    /** OFF는 알람이 없으므로 null */
    fun timeOf(context: Context, type: ShiftType): LocalTime? =
        when (type) {
            ShiftType.DAY -> dayTime(context)
            ShiftType.NIGHT -> nightTime(context)
            ShiftType.OFF -> null
        }

    fun save(context: Context, day: LocalTime, night: LocalTime) {
        prefs(context).edit()
            .putInt("day_h", day.hour).putInt("day_m", day.minute)
            .putInt("night_h", night.hour).putInt("night_m", night.minute)
            .apply()
    }

    private fun read(context: Context, prefix: String, default: LocalTime): LocalTime {
        val p = prefs(context)
        if (!p.contains("${prefix}_h")) return default
        return runCatching {
            LocalTime.of(p.getInt("${prefix}_h", default.hour), p.getInt("${prefix}_m", default.minute))
        }.getOrDefault(default)
    }
}
