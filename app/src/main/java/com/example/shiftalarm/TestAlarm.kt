package com.example.shiftalarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** 테스트 알람의 현재 상태 */
data class TestState(
    val status: Status,
    val label: String,
    val triggerAt: Long,      // 예약된 실행 시각
    val ringStartedAt: Long,  // 실제로 울리기 시작한 시각
    val lastSuccessAt: Long,  // 마지막으로 끝까지 울린 시각
    val ringMs: Long,         // 울리는 시간 (자동 종료까지)
) {
    enum class Status { IDLE, SCHEDULED, RINGING, SUCCESS, CANCELLED }
}

/** 2초/5초 뒤에 DAY · NIGHT · WAKE UP 알람음으로 울리는 테스트 알람. 달력과 상관없고, 근무 알람 목록에는 들어가지 않는다. */
object TestAlarm {
    private const val PREFS = "test_alarm"
    private const val REQUEST_CODE = 4242

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun alarmManager(context: Context) =
        context.getSystemService(AlarmManager::class.java)

    fun state(context: Context): TestState {
        val p = prefs(context)
        val status = runCatching { TestState.Status.valueOf(p.getString("status", null) ?: "") }
            .getOrDefault(TestState.Status.IDLE)
        val s = TestState(
            status = status,
            label = p.getString("label", "") ?: "",
            triggerAt = p.getLong("triggerAt", 0L),
            ringStartedAt = p.getLong("ringStartedAt", 0L),
            lastSuccessAt = p.getLong("lastSuccessAt", 0L),
            ringMs = p.getLong("ringMs", RingService.RING_MS),
        )
        // 울리는 중으로 남아 있는데 울림 시간이 지났으면 (서비스가 강제로 끝난 경우) 성공으로 본다
        val expired = s.ringStartedAt + s.ringMs
        return if (s.status == TestState.Status.RINGING && System.currentTimeMillis() >= expired) {
            s.copy(status = TestState.Status.SUCCESS, lastSuccessAt = expired)
        } else s
    }

    /** 테스트는 모두 8초 동안 울린다. */
    fun ringMsFor(@Suppress("UNUSED_PARAMETER") seconds: Int): Long = 8_000L

    /** 테스트할 알람음 (DAY / NIGHT / OFF = WAKE UP). 마지막으로 고른 것을 기억한다. */
    fun soundType(context: Context): ShiftType =
        runCatching { ShiftType.valueOf(prefs(context).getString("sound_type", "DAY") ?: "DAY") }
            .getOrDefault(ShiftType.DAY)

    fun soundTypeName(type: ShiftType) = when (type) {
        ShiftType.DAY -> "DAY"
        ShiftType.NIGHT -> "NIGHT"
        ShiftType.OFF -> "WAKE UP"
    }

    fun setSoundType(context: Context, type: ShiftType) {
        prefs(context).edit().putString("sound_type", type.name).apply()
    }

    fun schedule(context: Context, seconds: Int) {
        cancelPending(context)
        val ringMs = ringMsFor(seconds)
        val trigger = System.currentTimeMillis() + seconds * 1000L
        val type = soundType(context)
        val label = "${seconds}초 테스트 · ${soundTypeName(type)}"
        val fire = PendingIntent.getForegroundService(
            context,
            REQUEST_CODE,
            RingService.intentFor(
                context, label, "", test = true, ringMs = ringMs,
                sound = if (type == ShiftType.OFF) AlarmSettings.wakeSoundForRing(context) else AlarmSettings.soundOf(context, type),
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = PendingIntent.getActivity(
            context,
            REQUEST_CODE + 1,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager(context).setAlarmClock(AlarmManager.AlarmClockInfo(trigger, show), fire)
        save(
            context,
            state(context).copy(
                status = TestState.Status.SCHEDULED,
                label = label,
                triggerAt = trigger,
                ringStartedAt = 0L,
                ringMs = ringMs,
            ),
        )
    }

    /** 예약을 취소하고, 울리는 중이면 바로 멈춘다. */
    fun cancel(context: Context) {
        cancelPending(context)
        val prev = state(context)
        if (prev.status != TestState.Status.SCHEDULED && prev.status != TestState.Status.RINGING) return
        // 상태를 먼저 바꿔 둬야 울림 종료 처리가 "성공"으로 덮어쓰지 않는다
        save(context, prev.copy(status = TestState.Status.CANCELLED))
        if (prev.status == TestState.Status.RINGING) RingService.stop(context)
    }

    fun onRingStart(context: Context) {
        save(
            context,
            state(context).copy(
                status = TestState.Status.RINGING,
                ringStartedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun onRingEnd(context: Context) {
        val prev = state(context)
        if (prev.status != TestState.Status.RINGING) return
        save(
            context,
            prev.copy(status = TestState.Status.SUCCESS, lastSuccessAt = System.currentTimeMillis()),
        )
    }

    private fun cancelPending(context: Context) {
        val pi = PendingIntent.getForegroundService(
            context,
            REQUEST_CODE,
            RingService.intentFor(context, "", "", test = true),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager(context).cancel(pi)
        pi.cancel()
    }

    private fun save(context: Context, s: TestState) {
        prefs(context).edit()
            .putString("status", s.status.name)
            .putString("label", s.label)
            .putLong("triggerAt", s.triggerAt)
            .putLong("ringStartedAt", s.ringStartedAt)
            .putLong("lastSuccessAt", s.lastSuccessAt)
            .putLong("ringMs", s.ringMs)
            .apply()
    }
}
