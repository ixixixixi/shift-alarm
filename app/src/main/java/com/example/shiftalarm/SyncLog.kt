package com.example.shiftalarm

import android.content.Context
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 최근 동기화 기록. 바뀐 것(등록·제거)만 남기고, 최신 100줄까지 보관한다. */
object SyncLog {
    private const val PREFS = "sync_log"
    private const val KEY = "lines"
    private const val MAX_LINES = 100
    private val STAMP = DateTimeFormatter.ofPattern("MM/dd HH:mm")

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun add(context: Context, message: String) {
        val line = "[${LocalDateTime.now().format(STAMP)}] $message"
        val lines = (listOf(line) + recent(context)).take(MAX_LINES)
        prefs(context).edit().putString(KEY, lines.joinToString("\n")).apply()
    }

    /** 최신 기록이 맨 위 */
    fun recent(context: Context): List<String> =
        prefs(context).getString(KEY, null)
            ?.split("\n")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
}
