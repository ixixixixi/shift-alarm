package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate

/**
 * 동기화 기록. 알람 날짜별로 남기고, 화면에는 날짜가 가까운 순서(오늘·내일이 맨 위)로 보여 준다.
 * 지난 날짜의 기록은 지운다.
 */
object SyncLog {
    private const val PREFS = "sync_log"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 300

    private class Entry(val date: LocalDate, val recordedAt: Long, val message: String) {
        fun encode() = "$date|$recordedAt|$message"
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(context: Context): List<Entry> =
        prefs(context).getString(KEY, null)
            ?.split("\n")
            ?.mapNotNull { line ->
                val parts = line.split("|", limit = 3)
                if (parts.size < 3) return@mapNotNull null
                val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return@mapNotNull null
                val at = parts[1].toLongOrNull() ?: return@mapNotNull null
                Entry(date, at, parts[2])
            }
            ?: emptyList()

    /** date: 이 기록이 가리키는 알람 날짜 */
    @Synchronized
    fun add(context: Context, date: LocalDate, message: String) {
        val today = LocalDate.now()
        // 날짜마다 마지막 기록 하나만 남긴다: 같은 날짜의 예전 기록은 새 기록으로 바꾼다
        val entries = (load(context).filter { it.date != date } + Entry(date, System.currentTimeMillis(), message))
            .filter { !it.date.isBefore(today) }      // 지난 날짜는 버린다
            .sortedByDescending { it.recordedAt }
            .take(MAX_ENTRIES)
        prefs(context).edit().putString(KEY, entries.joinToString("\n") { it.encode() }).apply()
    }

    /** 이 날짜에 남은 기록이 있는지 */
    fun hasEntry(context: Context, date: LocalDate): Boolean =
        load(context).any { it.date == date }

    /** 화면에 보여 줄 기록 한 줄 */
    data class Item(val date: LocalDate, val recordedAt: Long, val tag: String, val message: String)

    /** 오늘부터 날짜 순서, 날짜마다 마지막 기록 하나. "DAY 대근 → 05:30 등록"을 태그와 내용으로 나눠 준다. */
    fun items(context: Context): List<Item> {
        val today = LocalDate.now()
        return load(context)
            .filter { !it.date.isBefore(today) }
            .groupBy { it.date }
            .map { (_, list) -> list.maxBy { it.recordedAt } }   // 예전 버전에서 쌓인 기록도 마지막 것만
            .sortedBy { it.date }
            .map {
                val tag = it.message.substringBefore(" → ", "")
                val msg = it.message.substringAfter(" → ", it.message)
                Item(it.date, it.recordedAt, tag, msg)
            }
    }

    /** 오늘부터 날짜 순서. 같은 날짜 안에서는 먼저 기록된 것이 위. */
    fun recent(context: Context): List<String> {
        val today = LocalDate.now()
        return load(context)
            .filter { !it.date.isBefore(today) }
            .sortedWith(compareBy<Entry>({ it.date }, { it.recordedAt }))
            .map { "${it.date.md()}  ${it.message}  (기록 ${it.recordedAt.clock("MM/dd HH:mm")})" }
    }
}
