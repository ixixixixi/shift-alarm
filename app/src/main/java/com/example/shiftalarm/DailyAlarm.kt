package com.example.shiftalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * 일상 알람 하나. 캘린더 근무와 상관없이 사용자가 직접 만든다 (휴대폰 시계 앱 알람처럼).
 * days가 비어 있으면 한 번만 울리는 알람이고, 울린 뒤 저절로 꺼진다.
 * date가 있으면 그 날짜에 한 번만 울린다 (주간 줄에서 날짜를 눌러 만든 알람).
 */
data class DailyAlarm(
    val id: Int,
    val time: LocalTime,
    val days: Set<DayOfWeek> = emptySet(),
    val label: String = "",
    val sound: String = "",          // 빈 값이면 휴대폰 기본 알람음
    val enabled: Boolean = true,
    val date: LocalDate? = null,      // 날짜 지정 알람이면 그날 한 번만 (days와 함께 쓰지 않는다)
) {
    val repeating: Boolean get() = days.isNotEmpty()

    /** 다음에 울릴 시각. 날짜 지정 알람은 그 날짜 시각 그대로 (이미 지났을 수 있다). */
    fun nextAt(now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        if (date != null) return date.atTime(time)
        var date = now.toLocalDate()
        repeat(8) {
            val at = date.atTime(time)
            if (at.isAfter(now) && (!repeating || date.dayOfWeek in days)) return at
            date = date.plusDays(1)
        }
        return now.toLocalDate().plusDays(1).atTime(time)
    }

    /** 날짜 지정 알람인데 그 시각이 이미 지났는지 */
    fun isExpired(now: LocalDateTime = LocalDateTime.now()): Boolean =
        date != null && !date.atTime(time).isAfter(now)

    /** "매일", "평일", "주말", "월 · 수 · 금" 또는 한 번 알람이면 "11월 12일 (목)" */
    fun repeatText(now: LocalDateTime = LocalDateTime.now()): String = when {
        date != null -> "${date.monthValue}월 ${date.dayOfMonth}일 (${date.dowKo()})"
        days.size == 7 -> "매일"
        days == WEEKDAYS -> "평일"
        days == WEEKEND -> "주말"
        repeating -> DayOfWeek.values().filter { it in days }.joinToString(" · ") { it.ko() }
        else -> nextAt(now).toLocalDate().let { "${it.monthValue}월 ${it.dayOfMonth}일 (${it.dowKo()})" }
    }

    companion object {
        val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    }
}

fun DayOfWeek.ko(): String = when (this) {
    DayOfWeek.MONDAY -> "월"; DayOfWeek.TUESDAY -> "화"; DayOfWeek.WEDNESDAY -> "수"
    DayOfWeek.THURSDAY -> "목"; DayOfWeek.FRIDAY -> "금"; DayOfWeek.SATURDAY -> "토"
    DayOfWeek.SUNDAY -> "일"
}

/** 일상 알람 저장 · 예약 */
object DailyAlarms {
    const val ACTION_DAILY = "com.example.shiftalarm.ACTION_DAILY"
    const val EXTRA_ID = "dailyId"
    const val EXTRA_DATE = "dailyDate"
    private const val PREFS = "daily_alarms"
    private const val KEY = "list"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun alarmManager(c: Context) = c.getSystemService(AlarmManager::class.java)

    /** 근무 알람(2억 대)·테스트·다시 울림과 겹치지 않는 requestCode */
    private fun requestCode(id: Int) = 7_000_000 + id

    // ---------- 저장 ----------

    fun all(c: Context): List<DailyAlarm> {
        val raw = prefs(c).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> runCatching { fromJson(arr.getJSONObject(i)) }.getOrNull() }
        }.getOrDefault(emptyList()).sortedBy { it.time }
    }

    fun get(c: Context, id: Int): DailyAlarm? = all(c).firstOrNull { it.id == id }

    @Synchronized
    private fun write(c: Context, list: List<DailyAlarm>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs(c).edit().putString(KEY, arr.toString()).apply()
    }

    fun newId(c: Context): Int = (all(c).maxOfOrNull { it.id } ?: 0) + 1

    /** 저장하고 바로 예약(또는 취소)한다 */
    fun save(c: Context, alarm: DailyAlarm) {
        write(c, all(c).filter { it.id != alarm.id } + alarm)
        if (alarm.enabled) schedule(c, alarm) else cancel(c, alarm.id)
        BootSnapshot.save(c)
        ShiftWidget.updateAll(c)
    }

    fun delete(c: Context, id: Int) {
        cancel(c, id)
        write(c, all(c).filter { it.id != id })
        BootSnapshot.save(c)
        ShiftWidget.updateAll(c)
    }

    /** 일상 알람을 한꺼번에 모두 켜거나 끈다 */
    fun setAllEnabled(c: Context, on: Boolean) {
        val list = all(c).map { it.copy(enabled = on) }
        write(c, list)
        list.forEach { if (on) schedule(c, it) else cancel(c, it.id) }
        BootSnapshot.save(c)
        ShiftWidget.updateAll(c)
    }

    fun setEnabled(c: Context, id: Int, on: Boolean) {
        get(c, id)?.let { save(c, it.copy(enabled = on)) }
    }

    private fun toJson(a: DailyAlarm) = JSONObject()
        .put("id", a.id)
        .put("time", a.time.toString())
        .put("days", JSONArray(a.days.map { it.value }))
        .put("label", a.label)
        .put("sound", a.sound)
        .put("enabled", a.enabled)
        .put("date", a.date?.toString() ?: "")

    private fun fromJson(o: JSONObject): DailyAlarm {
        val d = o.optJSONArray("days") ?: JSONArray()
        return DailyAlarm(
            id = o.getInt("id"),
            time = LocalTime.parse(o.getString("time")),
            days = (0 until d.length()).map { DayOfWeek.of(d.getInt(it)) }.toSet(),
            label = o.optString("label"),
            sound = o.optString("sound"),
            enabled = o.optBoolean("enabled", true),
            date = o.optString("date").takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    // ---------- 예약 ----------

    private fun pending(c: Context, id: Int, at: Long, flags: Int, label: String = "", sound: String = ""): PendingIntent? =
        PendingIntent.getBroadcast(
            c, requestCode(id),
            Intent(c, AlarmReceiver::class.java)
                .setAction(ACTION_DAILY)
                .putExtra(EXTRA_ID, id)
                .putExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, at)
                .putExtra(BootSnapshot.EXTRA_LABEL, label)
                .putExtra(BootSnapshot.EXTRA_SOUND, sound),
            flags,
        )

    fun triggerMillis(alarm: DailyAlarm): Long =
        alarm.nextAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun displayLabel(alarm: DailyAlarm) = alarm.label.ifBlank { "일상 알람" }

    fun schedule(c: Context, alarm: DailyAlarm) {
        // 날짜 지정 알람은 그 시각이 지났으면 걸지 않는다 (지난 시각으로 걸면 바로 울려 버린다)
        if (alarm.date != null && triggerMillis(alarm) <= System.currentTimeMillis()) {
            cancel(c, alarm.id)
            return
        }
        scheduleAt(c, alarm.id, triggerMillis(alarm), displayLabel(alarm), alarm.sound)
    }

    /** 재부팅 직후(잠금 해제 전)에도 쓰므로 설정을 읽지 않는다 */
    fun scheduleAt(c: Context, id: Int, at: Long, label: String, sound: String) {
        val fire = pending(c, id, at, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, label, sound) ?: return
        val show = PendingIntent.getActivity(
            c, requestCode(id), Intent(c, DailyActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
    }

    fun cancel(c: Context, id: Int) {
        pending(c, id, 0L, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
            alarmManager(c).cancel(it)
            it.cancel()
        }
    }

    /** 켜진 일상 알람을 모두 다시 건다 (앱 열기, 재부팅, 강제 종료 뒤 복구). 지난 날짜 지정 알람은 꺼진 것으로 정리한다 */
    fun syncAll(c: Context) {
        val now = LocalDateTime.now()
        var changed = false
        val list = all(c).map { a ->
            if (a.enabled && a.isExpired(now)) { changed = true; a.copy(enabled = false) } else a
        }
        if (changed) write(c, list)
        for (a in list) if (a.enabled) schedule(c, a) else cancel(c, a.id)
    }

    /** 알람 시각에 불린다. 울릴지 정하고, 반복 알람이면 다음 날짜를 건다. */
    fun onFire(c: Context, id: Int, scheduledAt: Long, lateLimitMs: Long) {
        val alarm = get(c, id) ?: return
        if (!alarm.enabled) return
        val late = System.currentTimeMillis() - scheduledAt > lateLimitMs
        if (alarm.repeating) {
            schedule(c, alarm)                              // 다음 요일
            BootSnapshot.save(c)
            ShiftWidget.updateAll(c)
        } else {
            save(c, alarm.copy(enabled = false))            // 한 번 알람은 울린 뒤 꺼짐
        }
        if (late) return
        RingService.start(c, label = displayLabel(alarm), timeText = scheduledAt.clock(), test = false, sound = alarm.sound)
    }
}
