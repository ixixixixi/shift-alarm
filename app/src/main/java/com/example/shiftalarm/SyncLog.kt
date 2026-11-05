package com.example.shiftalarm

import android.content.Context
import java.time.LocalDate

/**
 * 동기화 기록. 알람 날짜별로 모두 남겨 두고,
 * 목록에는 날짜마다 마지막 기록 하나만, 날짜를 누르면 그날 기록 전체를 보여 준다.
 * 지난 날짜의 기록은 지운다.
 */
object SyncLog {
    private const val PREFS = "sync_log"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 500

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

    private fun save(context: Context, entries: List<Entry>) {
        val today = LocalDate.now()
        val keep = entries
            .filter { !it.date.isBefore(today) }      // 지난 날짜는 지운다
            .sortedByDescending { it.recordedAt }
            .take(MAX_ENTRIES)
        prefs(context).edit().putString(KEY, keep.joinToString("\n") { it.encode() }).apply()
    }

    /** date: 이 기록이 가리키는 알람 날짜 */
    @Synchronized
    fun add(context: Context, date: LocalDate, message: String) {
        save(context, load(context) + Entry(date, System.currentTimeMillis(), message))
    }

    /** 지난 날짜 기록을 지운다. 동기화할 때마다 부른다. */
    @Synchronized
    fun prune(context: Context) {
        val all = load(context)
        val today = LocalDate.now()
        if (all.any { it.date.isBefore(today) }) save(context, all)
    }

    /** 이 날짜에 남은 기록이 있는지 */
    fun hasEntry(context: Context, date: LocalDate): Boolean =
        load(context).any { it.date == date }

    /** 화면에 보여 줄 기록 한 줄 */
    data class Item(val date: LocalDate, val recordedAt: Long, val tag: String, val message: String)

    private fun Entry.toItem() = Item(
        date,
        recordedAt,
        message.substringBefore(" → ", ""),
        message.substringAfter(" → ", message),
    )

    /** 목록용: 오늘부터 날짜 순서, 날짜마다 마지막 기록 하나와 그날 기록 수 */
    fun latestPerDate(context: Context): List<Pair<Item, Int>> {
        val today = LocalDate.now()
        return load(context)
            .filter { !it.date.isBefore(today) }
            .groupBy { it.date }
            .toSortedMap()
            .map { (_, list) -> list.maxBy { it.recordedAt }.toItem() to list.size }
    }

    /** 그날 기록 전체. 먼저 기록된 것이 위. */
    fun forDate(context: Context, date: LocalDate): List<Item> =
        load(context)
            .filter { it.date == date }
            .sortedBy { it.recordedAt }
            .map { it.toItem() }
}
