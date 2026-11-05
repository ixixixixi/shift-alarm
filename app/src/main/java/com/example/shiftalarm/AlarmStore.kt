package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 시스템에 등록해 둔 알람 한 건. time은 등록할 때의 시각이라, 나중에 설정을 바꿔도 그대로다. */
data class StoredAlarm(
    val date: LocalDate,
    val type: ShiftType,
    val title: String,
    val time: LocalTime,
) {
    val triggerMillis: Long
        get() = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/** 시스템에 실제로 등록해 둔 알람 목록 (날짜 -> 알람). 취소와 중복 방지, 화면 표시에 쓴다. */
object AlarmStore {
    private const val PREFS = "scheduled_alarms"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 저장 형식: "TYPE|HH:mm|제목". 예전 형식("DAY")도 읽는다. */
    fun all(context: Context): Map<LocalDate, StoredAlarm> =
        prefs(context).all.mapNotNull { (key, value) ->
            val date = runCatching { LocalDate.parse(key) }.getOrNull() ?: return@mapNotNull null
            val raw = value as? String ?: return@mapNotNull null
            val parts = raw.split("|", limit = 3)
            val type = runCatching { ShiftType.valueOf(parts[0]) }.getOrNull()
                ?: return@mapNotNull null
            val time = parts.getOrNull(1)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                ?: AlarmSettings.timeOf(context, type)
                ?: return@mapNotNull null
            val title = parts.getOrNull(2) ?: type.name
            date to StoredAlarm(date, type, title, time)
        }.toMap()

    fun put(context: Context, alarm: StoredAlarm) {
        prefs(context).edit()
            .putString(alarm.date.toString(), "${alarm.type.name}|${alarm.time}|${alarm.title}")
            .apply()
    }

    fun remove(context: Context, date: LocalDate) {
        prefs(context).edit().remove(date.toString()).apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
