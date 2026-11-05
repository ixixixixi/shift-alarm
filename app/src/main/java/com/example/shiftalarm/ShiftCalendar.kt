package com.example.shiftalarm

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** 휴대폰에 있는 캘린더 하나 (구글, 삼성 계정, 휴대폰 저장 등) */
data class CalendarInfo(
    val id: Long,
    val name: String,
    val account: String,
    val accountType: String,
) {
    /** "구글 · gearsof91@gmail.com" */
    val source: String
        get() {
            val kind = when {
                accountType == "com.google" -> "구글"
                accountType.startsWith("com.osp.app.signin") || accountType.contains("samsung", true) -> "삼성 계정"
                accountType == CalendarContract.ACCOUNT_TYPE_LOCAL || account.isBlank() -> "휴대폰"
                else -> accountType.substringAfterLast('.')
            }
            return if (account.isBlank() || account == name) kind else "$kind · $account"
        }
}

/** 어느 캘린더를 근무표로 쓸지. 고르지 않았으면 모든 캘린더를 읽는다. */
object CalendarChoice {
    private const val PREFS = "calendar_choice"
    private const val KEY = "id"
    const val ALL = -1L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 고른 캘린더 ID. 모든 캘린더면 null */
    fun get(context: Context): Long? =
        prefs(context).getLong(KEY, ALL).takeIf { it != ALL }

    fun set(context: Context, id: Long?) {
        prefs(context).edit().putLong(KEY, id ?: ALL).apply()
    }
}

/** 기기 캘린더(구글/삼성 계정/휴대폰 일정 모두)에서 근무 일정을 읽는다. */
object ShiftCalendar {

    private val PROJECTION = arrayOf(
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /** 휴대폰에 있는 캘린더 목록 */
    fun calendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        val list = mutableListOf<CalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection, null, null,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME + " ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    list += CalendarInfo(
                        id = c.getLong(0),
                        name = c.getString(1) ?: "(이름 없음)",
                        account = c.getString(2).orEmpty(),
                        accountType = c.getString(3).orEmpty(),
                    )
                }
            }
        }
        return list
    }

    /**
     * from ~ to 기간의 날짜별 근무 (종류 + 제목 원문).
     * calendarId: 이 캘린더만 읽는다. null이면 모든 캘린더. 기본값은 사용자가 고른 근무표 캘린더.
     * 같은 날 일정이 여러 개면 OFF > DAY > NIGHT 순으로 하나를 고른다.
     */
    fun readShifts(
        context: Context,
        from: LocalDate,
        to: LocalDate,
        calendarId: Long? = CalendarChoice.get(context),
    ): Map<LocalDate, DayShift> {
        if (!hasPermission(context)) return emptyMap()

        val zone = ZoneId.systemDefault()
        val begin = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val result = mutableMapOf<LocalDate, DayShift>()

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, end)
        }.build()
        val cursor = if (calendarId == null) {
            context.contentResolver.query(uri, PROJECTION, null, null, null)
        } else {
            context.contentResolver.query(
                uri, PROJECTION,
                CalendarContract.Instances.CALENDAR_ID + " = ?", arrayOf(calendarId.toString()),
                null,
            )
        }
        cursor?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0)?.trim() ?: continue
                val type = ShiftType.fromTitle(title) ?: continue
                val beginMillis = c.getLong(1)
                val endMillis = c.getLong(2)
                val allDay = c.getInt(3) == 1

                // 종일 일정은 UTC 자정으로 저장되어 있으므로 UTC 기준으로 날짜를 읽어야 하루 밀리지 않는다.
                val firstDate = Instant.ofEpochMilli(beginMillis)
                    .atZone(if (allDay) ZoneOffset.UTC else zone)
                    .toLocalDate()

                // 여러 날짜에 걸친 종일 일정(예: 11/6~11/7 NIGHT)은 하루하루 각각 근무로 본다.
                // 종일 일정의 END는 마지막 날의 다음 날 자정이므로 그 전날까지가 근무일이다.
                // 시간이 정해진 일정은 시작한 날 하루만 본다 (야간처럼 자정을 넘겨도 하루 근무).
                val lastDate = if (allDay) {
                    Instant.ofEpochMilli(endMillis).atZone(ZoneOffset.UTC).toLocalDate()
                        .minusDays(1)
                        .let { if (it.isBefore(firstDate)) firstDate else it }
                } else {
                    firstDate
                }

                var date = if (firstDate.isBefore(from)) from else firstDate
                val last = if (lastDate.isAfter(to)) to else lastDate
                while (!date.isAfter(last)) {
                    result.merge(date, DayShift(type, title)) { old, new ->
                        if (new.type.rank > old.type.rank) new else old
                    }
                    date = date.plusDays(1)
                }
            }
        }
        return result
    }
}
