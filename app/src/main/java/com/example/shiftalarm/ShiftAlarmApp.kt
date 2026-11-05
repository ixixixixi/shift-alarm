package com.example.shiftalarm

import android.app.Application
import android.content.Context
import android.os.Build
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 앱이 오류로 꺼질 때 오류 내용을 저장해 둔다. 다음에 앱을 열면 CrashActivity가 보여 준다. */
class ShiftAlarmApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { CrashLog.save(this, thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }
}

object CrashLog {
    private const val PREFS = "crash_log"
    private const val KEY = "last"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, threadName: String, error: Throwable) {
        val text = buildString {
            appendLine("시각: ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM/dd HH:mm:ss"))}")
            appendLine("기기: ${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("스레드: $threadName")
            appendLine()
            append(error.stackTraceToString().take(6000))
        }
        // 곧 프로세스가 죽으므로 apply()가 아니라 commit()으로 바로 쓴다
        prefs(context).edit().putString(KEY, text).commit()
    }

    fun last(context: Context): String? = prefs(context).getString(KEY, null)

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).commit()
    }
}
