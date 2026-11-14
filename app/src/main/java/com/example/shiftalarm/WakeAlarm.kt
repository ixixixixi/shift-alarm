package com.example.shiftalarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.time.LocalDate
import java.time.LocalTime

/**
 * 야간 근무 뒤 자고 일어나는 "기상 알람".
 *
 * 전날이 NIGHT인 날 낮에 한 번 더 울린다. 근무 알람과 따로 등록·저장된다.
 * - 야간 첫날 후: 오늘도 NIGHT (야간과 야간 사이)  → 기본 13:00
 * - 야간 끝난 후: 오늘은 NIGHT가 아님 (보통 OFF)  → 기본 13:00
 * 오늘이 DAY면 울리지 않는다. 전날 야간이 대근("NIGHT 대근")이면 울리지 않는다.
 */
object WakeAlarm {
    const val ACTION_WAKE = "com.example.shiftalarm.ACTION_WAKE"
    const val EXTRA_DATE = "date"
    const val EXTRA_KIND = "kind"
    const val EXTRA_SCHEDULED_AT = "scheduledAt"

    /** BETWEEN: 야간과 야간 사이, AFTER: 마지막 야간 다음 날 */
    enum class Kind(val label: String) { BETWEEN("야간 후 기상"), AFTER("야간 후 기상") }

    private const val STORE = "wake_alarms"
    private const val SKIPS = "wake_skips"
    private const val FORCED_ON = "wake_forced_on"
    private const val CUSTOM_TIMES = "wake_custom_times"

    private fun store(c: Context) = c.getSharedPreferences(STORE, Context.MODE_PRIVATE)
    private fun skips(c: Context) = c.getSharedPreferences(SKIPS, Context.MODE_PRIVATE)
    private fun forcedOn(c: Context) = c.getSharedPreferences(FORCED_ON, Context.MODE_PRIVATE)
    private fun customTimes(c: Context) = c.getSharedPreferences(CUSTOM_TIMES, Context.MODE_PRIVATE)
    private fun alarmManager(c: Context) = c.getSystemService(AlarmManager::class.java)

    /** 근무 알람(끝자리 0~2), 미리 알림(5~7)과 겹치지 않게 끝자리 8 */
    private fun requestCode(date: LocalDate): Int =
        (date.year * 10000 + date.monthValue * 100 + date.dayOfMonth) * 10 + 8

    /** 이 날 기상 알람이 필요한지. 필요 없으면 null */
    fun kindFor(yesterday: DayShift?, today: DayShift?): Kind? {
        if (yesterday?.type != ShiftType.NIGHT) return null
        // 대근으로 들어간 야간 다음 날은 기상 알람을 걸지 않는다 (정규 야간 뒤에만)
        if ("대근" in yesterday.title) return null
        return when (today?.type) {
            ShiftType.NIGHT -> Kind.BETWEEN
            ShiftType.DAY -> null      // 바로 주간 근무면 기상 알람은 의미 없다
            else -> Kind.AFTER         // OFF, 휴가, 일정 없음
        }
    }

    // ---------- 날짜별 켜기 / 끄기 ----------
    // 날짜별로 따로 켜거나 끈 것이 설정의 "야간 후 기상 알람" 스위치보다 우선한다.
    // 스위치를 꺼 둬도 따로 켠 날은 울리고, 스위치를 켜 둬도 따로 끈 날은 울리지 않는다.
    // 단, "전체 알람"이 꺼지면 아무것도 울리지 않는다.

    /** 이 날 기상 알람이 실제로 울리는지 */
    fun isActive(c: Context, date: LocalDate): Boolean {
        if (!AlarmSettings.allOn(c)) return false
        val key = date.toString()
        if (forcedOn(c).getBoolean(key, false)) return true
        if (skips(c).getBoolean(key, false)) return false
        return AlarmSettings.wakeOn(c)
    }

    fun isSkipped(c: Context, date: LocalDate) = !isActive(c, date)

    /** 날짜별로 따로 켜고 끈 것을 모두 지운다 (설정 스위치를 바꾸면 모든 날이 스위치를 따른다) */
    fun clearOverrides(c: Context) {
        skips(c).edit().clear().apply()
        forcedOn(c).edit().clear().apply()
    }

    /** 이 날만 켜기 / 끄기 */
    fun setActive(c: Context, date: LocalDate, on: Boolean) {
        val key = date.toString()
        if (on) {
            skips(c).edit().remove(key).apply()
            forcedOn(c).edit().putBoolean(key, true).apply()
        } else {
            forcedOn(c).edit().remove(key).apply()
            skips(c).edit().putBoolean(key, true).apply()
        }
    }

    // ---------- 날짜별 시간 ----------
    // 설정의 전체 기상 시간과 별개로, 그날만 다른 시간에 울리게 할 수 있다.

    /** 그날만 따로 정해 둔 시간 (없으면 null) */
    fun customTime(c: Context, date: LocalDate): LocalTime? =
        customTimes(c).getString(date.toString(), null)
            ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

    /** 그날 시간만 바꾼다. null이면 전체 설정 시간을 따른다 */
    fun setCustomTime(c: Context, date: LocalDate, time: LocalTime?) {
        val e = customTimes(c).edit()
        if (time == null) e.remove(date.toString()) else e.putString(date.toString(), time.toString())
        e.apply()
    }

    /** 화면에 보여 줄 시간: 그날 시간 → 등록된 시간 → 전체 설정 시간 */
    fun displayTime(c: Context, date: LocalDate, kind: Kind): LocalTime =
        customTime(c, date) ?: storedTime(c, date) ?: AlarmSettings.wakeTime(c, kind)

    // ---------- 등록 / 취소 ----------

    private fun pending(
        c: Context, date: LocalDate, kind: Kind?, at: Long, flags: Int, sound: String = "",
    ): PendingIntent? {
        val intent = Intent(c, AlarmReceiver::class.java)
            .setAction(ACTION_WAKE)
            .putExtra(EXTRA_DATE, date.toString())
            .putExtra(EXTRA_KIND, kind?.name ?: "")
            .putExtra(EXTRA_SCHEDULED_AT, at)
            .putExtra(BootSnapshot.EXTRA_LABEL, kind?.label ?: "야간 후 기상")
            .putExtra(BootSnapshot.EXTRA_SOUND, sound)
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
        val fire = pending(
            c, date, kind, at, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            sound = AlarmSettings.soundOf(c, ShiftType.OFF),
        ) ?: return false
        val show = PendingIntent.getActivity(
            c, requestCode(date), Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
        store(c).edit().putString(date.toString(), "${kind.name}|$time").apply()
        schedulePreview(c, date, at)
        return true
    }

    // ---------- 20분 전 무음 미리 알림 ----------
    // 자는 중일 수 있으므로 소리·진동 없이 알림 창에만 조용히 띄운다. "지금 끄기"로 그날 기상 알람을 끈다.

    const val ACTION_PREVIEW = "com.example.shiftalarm.WAKE_PREVIEW"
    const val ACTION_SKIP = "com.example.shiftalarm.WAKE_SKIP"
    private const val PREVIEW_CHANNEL = "wake_preview_silent"
    private const val PREVIEW_MS = 20 * 60_000L   // 기상 알람 20분 전

    private fun previewCode(date: LocalDate) =
        (date.year * 10000 + date.monthValue * 100 + date.dayOfMonth) * 10 + 9

    private fun notificationId(date: LocalDate) =
        2_500_000 + date.year % 100 * 10000 + date.monthValue * 100 + date.dayOfMonth

    private fun previewPending(c: Context, date: LocalDate, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            c, previewCode(date),
            Intent(c, WakePreviewReceiver::class.java).setAction(ACTION_PREVIEW).putExtra(EXTRA_DATE, date.toString()),
            flags,
        )

    private fun schedulePreview(c: Context, date: LocalDate, at: Long) {
        val showAt = at - PREVIEW_MS
        if (showAt <= System.currentTimeMillis()) {
            showPreview(c, date)
            return
        }
        val pi = previewPending(c, date, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) ?: return
        val am = alarmManager(c)
        runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, showAt, pi) }
            .onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, showAt, pi) } }
    }

    fun showPreview(c: Context, date: LocalDate) {
        if (!isActive(c, date)) return
        val time = storedTime(c, date) ?: return
        if (AlarmScheduler.triggerMillis(date, time) <= System.currentTimeMillis()) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(PREVIEW_CHANNEL, "기상 알람 미리 알림 (무음)", NotificationManager.IMPORTANCE_LOW).apply {
                description = "야간 후 기상 알람 20분 전에 소리·진동 없이 알려 줘요"
                setSound(null, null)
                enableVibration(false)
            },
        )
        val skip = PendingIntent.getBroadcast(
            c, previewCode(date),
            Intent(c, WakePreviewReceiver::class.java).setAction(ACTION_SKIP).putExtra(EXTRA_DATE, date.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            c, previewCode(date), Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = "${date.md()} ${time.hm()}에 울려요. 먼저 일어났다면 지금 꺼 두세요."
        val n = NotificationCompat.Builder(c, PREVIEW_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("곧 기상 알람이 울려요")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "지금 끄기", skip)
            .build()
        runCatching { nm.notify(notificationId(date), n) }
    }

    fun dismissPreview(c: Context, date: LocalDate) {
        runCatching { c.getSystemService(NotificationManager::class.java).cancel(notificationId(date)) }
    }

    /** 재부팅 직후 잠금 해제 전: 저장해 둔 목록으로 알람만 다시 건다 */
    fun scheduleLocked(c: Context, date: LocalDate, kind: Kind, at: Long, sound: String) {
        val fire = pending(c, date, kind, at, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE, sound)
            ?: return
        val show = PendingIntent.getActivity(
            c, requestCode(date), Intent(c, AlarmActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(c).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
    }

    /** 등록해 둔 기상 알람 (날짜 → 종류, 시각). 재부팅 대비 목록을 만들 때 쓴다 */
    fun stored(c: Context): Map<LocalDate, Pair<Kind, LocalTime>> =
        store(c).all.mapNotNull { (k, v) ->
            val date = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@mapNotNull null
            val parts = (v as? String)?.split("|") ?: return@mapNotNull null
            val kind = runCatching { Kind.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
            val time = parts.getOrNull(1)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
            date to (kind to time)
        }.toMap()

    fun cancel(c: Context, date: LocalDate) {
        pending(c, date, null, 0L, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
            alarmManager(c).cancel(it)
            it.cancel()
        }
        previewPending(c, date, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let {
            alarmManager(c).cancel(it)
            it.cancel()
        }
        dismissPreview(c, date)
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
            if (!isActive(c, date)) cancel(c, date)
            // 전날·당일 일정이 둘 다 안 읽힌 날은 판단할 수 없으니 지우지 않는다 (읽기가 끊긴 것일 수 있다)
            else if (date !in wanted && (shifts.containsKey(date) || shifts.containsKey(date.minusDays(1)))) cancel(c, date)
        }
        for (prefs in listOf(skips(c), forcedOn(c), customTimes(c))) {
            for (key in prefs.all.keys.toList()) {
                val date = runCatching { LocalDate.parse(key) }.getOrNull()
                if (date == null || date.isBefore(today)) prefs.edit().remove(key).apply()
            }
        }

        // 필요한 알람 걸기 (시간 설정이 바뀌었으면 새 시각으로 덮어쓴다)
        for ((date, kind) in wanted) {
            if (!isActive(c, date)) continue
            val time = customTime(c, date) ?: AlarmSettings.wakeTime(c, kind)
            if (AlarmScheduler.triggerMillis(date, time) <= now) continue
            val same = storedTime(c, date) == time &&
                store(c).getString(date.toString(), "")!!.startsWith(kind.name) && isRegistered(c, date)
            if (same) continue
            cancel(c, date)
            schedule(c, date, kind, time)
        }
    }
}

/** 기상 알람 20분 전 무음 미리 알림 / 그 알림의 "지금 끄기" */
class WakePreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val date = runCatching { LocalDate.parse(intent.getStringExtra(WakeAlarm.EXTRA_DATE)) }.getOrNull() ?: return
        when (intent.action) {
            WakeAlarm.ACTION_PREVIEW -> WakeAlarm.showPreview(context, date)
            WakeAlarm.ACTION_SKIP -> {
                WakeAlarm.setActive(context, date, false)
                WakeAlarm.cancel(context, date)
                ShiftWidget.updateAll(context)
                BootSnapshot.save(context)
            }
        }
    }
}
