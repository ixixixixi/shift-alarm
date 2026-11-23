package com.example.shiftalarm

import android.content.Context

/**
 * 알람 발화 기록. 울렸는지, 안 울렸으면 왜인지를 최근 60건 남긴다.
 * 기록이 없으면 "안 울린 알람"은 원인을 영원히 알 수 없으므로, 종료 경로마다 한 줄씩 남긴다.
 * onReceive에서 동기(commit)로 써야 프로세스가 바로 죽어도 남는다.
 */
object RingLog {
    private const val PREFS = "ring_log"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 60

    const val RANG = "RANG"               // 정상으로 울림
    const val CAL_EMPTY = "CAL_EMPTY"     // 캘린더가 통째로 비어 읽기 실패로 판단 → 저장된 이름으로 울림
    const val CAL_CHANGED = "CAL_CHANGED" // 그날 일정만 바뀜 → 울리지 않음
    const val SKIPPED = "SKIPPED_USER"    // 건너뛰기한 날
    const val DISABLED = "DISABLED"       // 설정에서 꺼짐 (기상은 날짜별 비활성 포함)
    const val LATE = "LATE_DROPPED"       // 너무 늦게 도착해 버림

    /** key 예: "2026-11-24/DAY", "2026-11-24/WAKE" */
    @Synchronized
    fun record(context: Context, key: String, scheduledAt: Long, outcome: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getString(KEY, null)?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
        val line = "$key|$scheduledAt|${System.currentTimeMillis()}|$outcome"
        prefs.edit().putString(KEY, (old + line).takeLast(MAX_ENTRIES).joinToString("\n")).commit()
    }

    /** 저장된 기록 전체. 오래된 것이 위. */
    fun entries(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
}
