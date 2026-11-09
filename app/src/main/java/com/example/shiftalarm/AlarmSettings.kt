package com.example.shiftalarm

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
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

    // ---------- 알람음 ----------
    // 저장값은 소리 주소(URI) 문자열. 빈 값이면 휴대폰 기본 알람음.

    // 알람음 칸은 세 개: DAY / NIGHT / WAKE UP(야간 후 기상). WAKE UP 칸은 ShiftType.OFF 자리를 쓴다.
    private fun soundKey(type: ShiftType) = when (type) {
        ShiftType.DAY -> "day_sound"
        ShiftType.NIGHT -> "night_sound"
        ShiftType.OFF -> "wake_sound"
    }

    fun soundOf(context: Context, type: ShiftType): String =
        prefs(context).getString(soundKey(type), "").orEmpty()

    /** 알람음 이름: 파일이면 파일 이름, 기본 알람음이면 그 소리 이름 */
    fun soundName(context: Context, type: ShiftType): String {
        val raw = soundOf(context, type)
        if (raw.isBlank()) return "휴대폰 기본 알람음"
        val uri = Uri.parse(raw)
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name -> if (name.isNotBlank()) return name }
            }
        }
        runCatching { RingtoneManager.getRingtone(context, uri)?.getTitle(context) }.getOrNull()
            ?.let { if (it.isNotBlank()) return it }
        return "고른 소리 (찾을 수 없으면 기본 알람음)"
    }

    fun setSound(context: Context, type: ShiftType, uri: String) {
        prefs(context).edit().putString(soundKey(type), uri).apply()
    }

    /** 기상 알람만 시스템 알람음을 무작위로 고를 수 있다. */
    fun isWakeRandom(context: Context): Boolean =
        prefs(context).getBoolean("wake_random", false) ||
            (prefs(context).getBoolean("wake_random_migrated", false).not() &&
                context.getSharedPreferences("music_service_shortcuts", Context.MODE_PRIVATE)
                    .getString(ShiftType.OFF.name, "") == "시스템 알람음 랜덤")

    fun setWakeRandom(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putBoolean("wake_random", enabled)
            .putBoolean("wake_random_migrated", true)
            .apply()
    }

    fun wakeSoundForRing(context: Context): String {
        if (!isWakeRandom(context)) return soundOf(context, ShiftType.OFF)
        return runCatching {
            val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_ALARM) }
            val cursor = manager.cursor
            val choices = mutableListOf<String>()
            for (i in 0 until cursor.count) {
                manager.getRingtoneUri(i)?.toString()?.let { choices.add(it) }
            }
            choices.randomOrNull() ?: soundOf(context, ShiftType.OFF)
        }.getOrElse { soundOf(context, ShiftType.OFF) }
    }

    // ---------- 켜기 / 끄기 ----------
    // 전체 스위치가 꺼지면 DAY·NIGHT 모두 울리지 않는다. 각 스위치 값은 따로 기억한다.

    fun allOn(context: Context) = prefs(context).getBoolean("all_on", true)
    fun dayOn(context: Context) = prefs(context).getBoolean("day_on", true)
    fun nightOn(context: Context) = prefs(context).getBoolean("night_on", true)

    fun setAllOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("all_on", on).apply()
    fun setDayOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("day_on", on).apply()
    fun setNightOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("night_on", on).apply()

    /** 이 근무 종류의 알람이 켜져 있는지 (전체 스위치 포함) */
    fun isEnabled(context: Context, type: ShiftType): Boolean = allOn(context) && when (type) {
        ShiftType.DAY -> dayOn(context)
        ShiftType.NIGHT -> nightOn(context)
        ShiftType.OFF -> false
    }

    // ---------- 야간 후 기상 알람 ----------
    private val DEFAULT_WAKE: LocalTime = LocalTime.of(13, 0)

    fun wakeOn(context: Context) = prefs(context).getBoolean("wake_on", true)
    fun setWakeOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean("wake_on", on).apply()

    /** 전체 스위치와 기상 알람 스위치가 모두 켜져 있는지 (날짜별로 따로 켠 날은 WakeAlarm.isActive) */
    fun wakeEnabled(context: Context) = allOn(context) && wakeOn(context)

    /** 야간 후 기상 시간 (야간 사이 / 야간 끝난 날 모두 같은 시간). 예전에 따로 저장한 값이 있으면 그것을 쓴다. */
    fun wakeTime(context: Context): LocalTime {
        val old = if (prefs(context).contains("wake_between_h")) read(context, "wake_between", DEFAULT_WAKE) else DEFAULT_WAKE
        return read(context, "wake", old)
    }

    fun wakeTime(context: Context, @Suppress("UNUSED_PARAMETER") kind: WakeAlarm.Kind): LocalTime = wakeTime(context)

    fun saveWake(context: Context, time: LocalTime) {
        prefs(context).edit().putInt("wake_h", time.hour).putInt("wake_m", time.minute).apply()
    }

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
