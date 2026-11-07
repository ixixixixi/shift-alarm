package com.example.shiftalarm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalTime

/**
 * 홈 화면 위젯: 다가오는 DAY/NIGHT 알람 최대 3개 (시간 · 근무 이름 · 날짜 · ON/OFF).
 * ON/OFF를 누르면 그날 알람만 끄거나 다시 켠다 (앱의 건너뛰기와 같다).
 * 위젯의 나머지 부분을 누르면 앱이 열린다.
 * 동기화·알람 울림·건너뛰기 때 갱신되고, 30분마다 한 번 더 갱신된다.
 */
class ShiftWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull() ?: return
            val pending = goAsync()
            val app = context.applicationContext
            Thread {
                try {
                    if (intent.getBooleanExtra(EXTRA_WAKE, false)) {
                        WakeAlarm.setSkipped(app, date, !WakeAlarm.isSkipped(app, date))
                        ShiftSync.sync(app)   // 기상 알람 다시 맞추고 위젯도 갱신
                    } else if (SkipStore.isSkipped(app, date)) AlarmSkip.unskip(app, date)   // 다시 켜기 (동기화 포함)
                    else AlarmSkip.skip(app, date)                                   // 그날만 끄기
                    updateAll(app)
                } finally {
                    pending.finish()
                }
            }.start()
            return
        }
        super.onReceive(context, intent)
    }

    /** 위젯 한 줄 */
    private class Row(
        val date: LocalDate, val type: ShiftType, val title: String, val time: LocalTime, val on: Boolean,
        val wake: Boolean = false,
    ) {
        val at: Long get() = AlarmScheduler.triggerMillis(date, time)
    }

    companion object {
        private const val ACTION_TOGGLE = "com.example.shiftalarm.WIDGET_TOGGLE"
        private const val EXTRA_DATE = "date"
        private const val EXTRA_WAKE = "wake"

        private val ROWS = listOf(
            intArrayOf(R.id.row1, R.id.row1Icon, R.id.row1Time, R.id.row1Label, R.id.row1Date, R.id.row1Toggle),
            intArrayOf(R.id.row2, R.id.row2Icon, R.id.row2Time, R.id.row2Label, R.id.row2Date, R.id.row2Toggle),
            intArrayOf(R.id.row3, R.id.row3Icon, R.id.row3Time, R.id.row3Label, R.id.row3Date, R.id.row3Toggle),
        )

        /** 위젯이 하나라도 있으면 다시 그린다 */
        fun updateAll(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, ShiftWidget::class.java))
                if (ids.isNotEmpty()) render(context, manager, ids)
            }
        }

        /** 다가오는 근무 알람: 캘린더 기준, 설정에서 켠 종류만. 건너뛴 날은 OFF로 보여 준다. */
        private fun upcoming(context: Context): List<Row> {
            val today = LocalDate.now()
            val now = System.currentTimeMillis()
            val stored = AlarmStore.all(context)
            val skipped = SkipStore.all(context)
            val all = ShiftCalendar.readShifts(context, today.minusDays(1), today.plusDays(ShiftSync.DAYS_AHEAD))
            // 야간 뒤 기상 알람
            val wakes = if (!AlarmSettings.wakeEnabled(context)) emptyList() else all.keys
                .filter { !it.isBefore(today) }
                .mapNotNull { date ->
                    val kind = WakeAlarm.kindFor(all[date.minusDays(1)], all[date]) ?: return@mapNotNull null
                    val time = WakeAlarm.storedTime(context, date) ?: AlarmSettings.wakeTime(context, kind)
                    if (AlarmScheduler.triggerMillis(date, time) <= now) return@mapNotNull null
                    Row(date, ShiftType.OFF, kind.label, time, on = !WakeAlarm.isSkipped(context, date), wake = true)
                }
            val shifts = all.filterKeys { !it.isBefore(today) }
                .toSortedMap()
                .mapNotNull { (date, shift) ->
                    if (shift.type == ShiftType.OFF || !AlarmSettings.isEnabled(context, shift.type)) return@mapNotNull null
                    val time = stored[date]?.takeIf { it.type == shift.type }?.time
                        ?: AlarmSettings.timeOf(context, shift.type) ?: return@mapNotNull null
                    if (AlarmScheduler.triggerMillis(date, time) <= now) return@mapNotNull null
                    Row(date, shift.type, shift.title, time, on = date !in skipped)
                }
            return (shifts + wakes).sortedBy { it.at }.take(ROWS.size)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val rows = upcoming(context)
            val views = RemoteViews(context.packageName, R.layout.widget_alarms)

            ROWS.forEachIndexed { i, r ->
                val row = rows.getOrNull(i)
                if (row == null) {
                    views.setViewVisibility(r[0], View.GONE)
                    return@forEachIndexed
                }
                views.setViewVisibility(r[0], View.VISIBLE)
                views.setImageViewResource(
                    r[1],
                    if (row.type == ShiftType.NIGHT) R.drawable.ic_widget_moon else R.drawable.ic_widget_sun,   // 기상 알람은 해
                )
                views.setTextViewText(r[2], row.time.hm())
                views.setTextViewText(r[3], row.title)
                views.setTextViewText(r[4], "${row.date.monthValue}월 ${row.date.dayOfMonth}일 (${row.date.dowKo()})")

                // 꺼진 알람은 글자를 흐리게
                val main = if (row.on) Color.parseColor("#3A2618") else Color.parseColor("#B9A08A")
                val sub = if (row.on) Color.parseColor("#5C4636") else Color.parseColor("#B9A08A")
                views.setTextColor(r[2], main)
                views.setTextColor(r[3], sub)
                views.setTextColor(r[4], sub)

                views.setTextViewText(r[5], if (row.on) "ON" else "OFF")
                views.setTextColor(r[5], if (row.on) Color.WHITE else Color.parseColor("#7A6656"))
                views.setInt(
                    r[5], "setBackgroundResource",
                    if (row.on) R.drawable.widget_toggle_on else R.drawable.widget_toggle_off,
                )
                views.setContentDescription(
                    r[5],
                    "${row.date.md()} ${if (row.wake) "기상 " else ""}알람 " + if (row.on) "끄기" else "켜기",
                )

                val toggle = PendingIntent.getBroadcast(
                    context,
                    9100 + i,
                    Intent(context, ShiftWidget::class.java)
                        .setAction(ACTION_TOGGLE)
                        .putExtra(EXTRA_DATE, row.date.toString())
                        .putExtra(EXTRA_WAKE, row.wake),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(r[5], toggle)
            }
            views.setViewVisibility(R.id.widgetEmpty, if (rows.isEmpty()) View.VISIBLE else View.GONE)

            val open = PendingIntent.getActivity(
                context,
                9001,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
            manager.updateAppWidget(ids, views)
        }
    }
}
