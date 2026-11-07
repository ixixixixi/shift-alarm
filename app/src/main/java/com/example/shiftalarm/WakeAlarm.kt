package com.example.shiftalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.LocalTime

/**
 * 야간 근무 뒤 자고 일어나는 "기상 알람".
 *
 * 전날이 NIGHT인 날 낮에 한 번 더 울린다. 근무 알람과 따로 등록·저장된다.
 * - 야간 첫날 후: 오늘도 NIGHT (야간과 야간 사이)  → 기본 13:00
 * - 야간 끝난 후: 오늘은 NIGHT가 아님 (보통 OFF)  → 기본 13:00
 * 오늘이 DAY면 울리지 않는다.
 */
object WakeAlarm {
    const val ACTION_WAKE = "com.example.shiftalarm.ACTION_WAKE"
    const val EXTRA_DATE = "date"
    const val EXTRA_KIND = "kind"
    const val EXTRA_SCHEDULED_AT = "scheduledAt"

    /** BETWEEN: 야간과 야간 사이, AFTER: 마지막 야간 다음 날 */
    enum class Kind(val label: String) { BETWEEN("야간 첫날 후 기상"), AFTER("야간 끝난 후 기상") }

    private const val STORE = "wake_alarms"
    private const val SKIPS = "wake_skips"

    private fun store(c: Context) = c.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    private fun skips(c: Context) = c.getSharedPreferences(SKIPS, Context.MODE_PRIVATE)
    private fun alarmManager(c: Context) = c.getSystemService(AlarmManager::class.java)

    /** 근무 알람(끝자리 0~2), 미리 알림(5~7)과 겹치지 않게 끝자리 8 */
    private fun requestCode(date: LocalDate): Int =
        (date.year * 10000 + date.monthValue * 100 + date.dayOfMonth) * 10 + 8

    /** 이 날 기상 알람이 필요한지. 필요 없으면 null */
    fun kindFor(yesterday: DayShift?, today: DayShift?): Kind? {
        if (yesterday?.type != ShiftType.NIGHT) return null
        return when (today?.type) {
            ShiftType.NIGHT -> Kind.BETWEEN
            ShiftType.DAY -> null      // 바로 주간 근무면 기상 알람은 의미 없다
            else -> Kind.AFTER         // OFF, 휴가, 일정 없음
        }
    }

    // ---------- 건너뛰기 (목록에서 이 날 기상 알람만 끄기) ----------

    fun isSkipped(c: Context, date: LocalDate) = skips(c).getBoolean(date.toString(), false)

    fun setSkipped(c: Context, date: LocalDate, skipped: Boolean) {
        if (skipped) skips(c).edit().putBoolean(date.toString(), true).apply()
        else skips(c).edit().remove(date.toString()).apply()
    }

    // ---------- 등록 / 취소 ----------

    private fun pending(c: Context, date: LocalDate, kind: Kind?, at: Long, flags: Int): PendingIntent? {
        val intent = Intent(c, AlarmReceiver::class.java)
            .setAction(ACTION_WAKE)
            .putExtra(EXTRA_DATE, date.toString())
            .putExtra(EXTRA_KIND, kind?.name ?: "")
            .putExtra(EXTRA_SCHEDULED_AT, at)
        return PendingIntent.getBroadcast(c, requestCode(date), intent, flags)
    }

    fun isRegistered(c: Context, date: LocalDate): Boolean =
        pending(c, date, null, 0L, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) != null

    /** 등록해 둔 시각 (없으면 null) */
    fun storedTime(c: Context, date: LocalDate): LocalTime? =
        store(c).getString(date.toString(), null)?.split("|")?.getOrNull(1)
            ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    private fun schedule(c: Context, date: LocalDate, kind: Kind, time: LocalTime): Boolean {
        val at = AlarmScheduler.triggerMillis(date, time)
        if (at <= System.currentTimeMillis()) return false
        val fire = pending(c, date, kind, at, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            ?: return false
        val show = PendingIntent.getActivity(
            c, requestCode(date), Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
        store(c).edit().putString(date.toString(), "${kind.name}|$time").apply()
        return true
    }

    fun cancel(c: Context, date: LocalDate) {
        pending(c, date, null, 0L, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
            alarmManager(c).cancel(it)
            it.cancel()
        }
        store(c).edit().remove(date.toString()).apply()
    }

    fun forget(c: Context, date: LocalDate) {
        store(c).edit().remove(date.toString()).apply()
    }

    /**
     * 달력에 맞춰 기상 알람을 건다/지운다. shifts에는 어제부터의 근무가 들어 있어야 한다.
     * ShiftSync에서 근무 알람을 맞춘 뒤 부른다.
     */
    fun sync(c: Context, shifts: Map<LocalDate, DayShift>, today: LocalDate, lastDay: LocalDate) {
        val now = System.currentTimeMillis()
        val wanted = mutableMapOf<LocalDate, Kind>()
        var d = today
        while (!d.isAfter(lastDay)) {
            kindFor(shifts[d.minusDays(1)], shifts[d])?.let { wanted[d] = it }
            d = d.plusDays(1)
        }

        // 필요 없어진 알람 지우기 (지난 날짜 기록도 정리)
        for (key in store(c).all.keys.toList()) {
            val date = runCatching { LocalDate.parse(key) }.getOrNull()
            if (date == null || date.isBefore(today)) { store(c).edit().remove(key).apply(); continue }
            if (date.isAfter(lastDay)) continue
            if (date !in wanted || !AlarmSettings.wakeEnabled(c) || isSkipped(c, date)) cancel(c, date)
        }
        for (key in skips(c).all.keys.toList()) {
            val date = runCatching { LocalDate.parse(key) }.getOrNull()
            if (date == null || date.isBefore(today)) skips(c).edit().remove(key).apply()
        }
        if (!AlarmSettings.wakeEnabled(c)) return

        // 필요한 알람 걸기 (시간 설정이 바뀌었으면 새 시각으로 덮어쓴다)
        for ((date, kind) in wanted) {
            if (isSkipped(c, date)) continue
            val time = AlarmSettings.wakeTime(c, kind)
            if (AlarmScheduler.triggerMillis(date, time) <= now) continue
            val same = storedTime(c, date) == time &&
                store(c).getString(date.toString(), "")!!.startsWith(kind.name) && isRegistered(c, date)
            if (same) continue
            cancel(c, date)
            schedule(c, date, kind, time)
        }
    }
}
