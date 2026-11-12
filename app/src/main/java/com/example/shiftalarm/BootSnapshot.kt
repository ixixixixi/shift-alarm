package com.example.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import java.time.LocalDate

/**
 * 재부팅 대비 알람 목록.
 *
 * 삼성 "자동 재시작"처럼 밤사이 휴대폰이 다시 켜지면, 잠금을 한 번 풀기 전까지는
 * 앱의 설정·캘린더를 읽을 수 없어 알람을 다시 걸 수 없다.
 * 그래서 동기화할 때마다 앞으로 울릴 알람 목록을 "잠금 전에도 읽을 수 있는 저장소"에 복사해 두고,
 * 재부팅 직후(잠금 해제 전)에는 이 목록대로 알람만 다시 건다.
 * 잠금을 풀면 평소처럼 캘린더 기준으로 다시 맞춘다.
 */
object BootSnapshot {
    const val EXTRA_LABEL = "lockLabel"
    const val EXTRA_SOUND = "lockSound"
    private const val PREFS = "boot_snapshot"
    private const val KEY = "alarms"
    private const val SEP = "\u001F"

    private fun prefs(context: Context) =
        context.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isUnlocked(context: Context): Boolean =
        runCatching { context.getSystemService(UserManager::class.java).isUserUnlocked }.getOrDefault(true)

    /** 지금 등록된 알람으로 목록을 새로 쓴다. 잠금 해제 상태에서만 부른다. */
    fun save(context: Context) {
        if (!isUnlocked(context)) return
        runCatching {
            val now = System.currentTimeMillis()
            val lines = mutableSetOf<String>()
            for (a in AlarmStore.all(context).values) {
                if (a.triggerMillis <= now || SkipStore.isSkipped(context, a.date)) continue
                if (!AlarmSettings.isEnabled(context, a.type)) continue
                lines += listOf("S", a.triggerMillis, a.date, a.type.name, a.title, AlarmSettings.soundOf(context, a.type))
                    .joinToString(SEP)
            }
            val wakeSound = AlarmSettings.soundOf(context, ShiftType.OFF)
            for ((date, v) in WakeAlarm.stored(context)) {
                val at = AlarmScheduler.triggerMillis(date, v.second)
                if (at <= now || !WakeAlarm.isActive(context, date)) continue
                lines += listOf("W", at, date, v.first.name, v.first.label, wakeSound).joinToString(SEP)
            }
            for (d in DailyAlarms.all(context)) {
                if (!d.enabled) continue
                val at = DailyAlarms.triggerMillis(d)
                if (at <= now) continue
                lines += listOf("D", at, d.id, "", DailyAlarms.displayLabel(d), d.sound)
                    .joinToString(SEP)
            }
            prefs(context).edit().putStringSet(KEY, lines).apply()
        }
    }

    /** 재부팅 직후(잠금 해제 전) 목록대로 알람을 다시 건다 */
    fun restoreLocked(context: Context) {
        val now = System.currentTimeMillis()
        val lines = runCatching { prefs(context).getStringSet(KEY, emptySet()).orEmpty() }.getOrDefault(emptySet())
        for (line in lines) {
            runCatching {
                val p = line.split(SEP)
                val at = p[1].toLong()
                if (at <= now) return@runCatching
                if (p[0] == "D") {
                    DailyAlarms.scheduleAt(context, p[2].toInt(), at, p[4], p[5])
                    return@runCatching
                }
                val date = LocalDate.parse(p[2])
                when (p[0]) {
                    "S" -> AlarmScheduler.scheduleLocked(context, date, ShiftType.valueOf(p[3]), at, p[4], p[5])
                    "W" -> WakeAlarm.scheduleLocked(context, date, WakeAlarm.Kind.valueOf(p[3]), at, p[5])
                }
            }
        }
    }
}

/** 재부팅 직후, 잠금을 풀기 전에 불린다 */
class LockedBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        if (BootSnapshot.isUnlocked(context)) return   // 이미 잠금이 풀렸으면 BootReceiver가 처리한다
        BootSnapshot.restoreLocked(context)
    }
}
