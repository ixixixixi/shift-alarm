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

private const val ACTION_TOGGLE = "com.example.shiftalarm.WIDGET_TOGGLE"
private const val ACTION_TOGGLE4 = "com.example.shiftalarm.WIDGET_TOGGLE4"
private const val EXTRA_DATE = "date"
private const val EXTRA_WAKE = "wake"

/** 위젯 한 줄 */
internal class WidgetRow(
    val date: LocalDate, val type: ShiftType, val title: String, val time: LocalTime, val on: Boolean,
    val wake: WidgetWakePill? = null,   // NIGHT 줄: 다음 날 기상 알람
    val passed: Boolean = false,  // 근무 알람은 이미 울림 (기상 알람만 남음)
    val wakeOnly: Boolean = false, // 오늘 기상 알람만 있는 줄 (ON/OFF가 기상 알람을 끈다)
)

/** NIGHT 줄 오른쪽 기상 알약. date는 실제로 깨는 날(다음 날) — 알약에도 그 날짜를 같이 적는다 */
internal class WidgetWakePill(val date: LocalDate, val time: LocalTime, val on: Boolean)

/**
 * 홈 화면 위젯: 다가오는 DAY/NIGHT 알람 최대 3개 (시간 · 근무 이름 · 날짜 · ON/OFF).
 * ON/OFF를 누르면 그날 알람만 끄거나 다시 켠다 (앱의 건너뛰기와 같다).
 * 위젯의 나머지 부분을 누르면 앱이 열린다.
 * 동기화·알람 울림·건너뛰기 때 갱신되고, 30분마다 한 번 더 갱신된다.
 * 4개짜리 큰 위젯(ShiftWidget4)과 그리기·토글 로직을 함께 쓴다.
 */
class ShiftWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            val pending = goAsync()
            handleToggle(context, intent) { pending.finish() }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private val ROWS = listOf(
            intArrayOf(R.id.row1, R.id.row1Icon, R.id.row1Time, R.id.row1Label, R.id.row1Date, R.id.row1Toggle, R.id.row1Wake),
            intArrayOf(R.id.row2, R.id.row2Icon, R.id.row2Time, R.id.row2Label, R.id.row2Date, R.id.row2Toggle, R.id.row2Wake),
            intArrayOf(R.id.row3, R.id.row3Icon, R.id.row3Time, R.id.row3Label, R.id.row3Date, R.id.row3Toggle, R.id.row3Wake),
        )

        /** 위젯이 하나라도 있으면 다시 그린다 */
        fun updateAll(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, ShiftWidget::class.java))
                if (ids.isNotEmpty()) render(context, manager, ids)
                val ids4 = manager.getAppWidgetIds(ComponentName(context, ShiftWidget4::class.java))
                if (ids4.isNotEmpty()) ShiftWidget4.render(context, manager, ids4)
            }
            // 카드형 위젯들도 같이 갱신
            ShiftNextWidget.updateAll(context)
            DailyWidget.updateAll(context)
        }

        /** ON/OFF 토글 처리 (3개·4개 위젯 공용). 비동기로 돌리고 끝나면 모든 위젯을 갱신한다 */
        internal fun handleToggle(context: Context, intent: Intent, onDone: () -> Unit = {}) {
            val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull()
            if (date == null) { onDone(); return }
            val app = context.applicationContext
            Thread {
                try {
                    if (intent.getBooleanExtra(EXTRA_WAKE, false)) {
                        WakeAlarm.setActive(app, date, !WakeAlarm.isActive(app, date))
                        ShiftSync.sync(app)   // 기상 알람 다시 맞추고 위젯도 갱신
                    } else if (SkipStore.isSkipped(app, date)) AlarmSkip.unskip(app, date)   // 다시 켜기 (동기화 포함)
                    else AlarmSkip.skip(app, date)                                   // 그날만 끄기
                    updateAll(app)
                } finally {
                    onDone()
                }
            }.start()
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            renderList(
                context, manager, ids,
                layout = R.layout.widget_alarms, rowIds = ROWS,
                receiver = ShiftWidget::class.java, toggleAction = ACTION_TOGGLE,
                openCode = 9001, toggleBase = 9100, wakeBase = 9200, limit = ROWS.size,
            )
        }

        /** 다가오는 근무 알람: 캘린더 기준, 설정에서 켠 종류만. 건너뛴 날은 OFF로 보여 준다. */
        internal fun upcoming(context: Context, limit: Int): List<WidgetRow> {
            val today = LocalDate.now()
            val now = System.currentTimeMillis()
            val stored = AlarmStore.all(context)
            val skipped = SkipStore.all(context)
            val all = ShiftCalendar.readShifts(context, today.minusDays(1), today.plusDays(ShiftSync.DAYS_AHEAD))
            // NIGHT 다음 날 기상 알람: 켜져 있고 아직 안 지난 것만 보여 준다 (꺼져 있으면 숨김)
            fun wakeAfter(night: LocalDate): WidgetWakePill? {
                val day = night.plusDays(1)
                if (!WakeAlarm.isActive(context, day)) return null
                val kind = WakeAlarm.kindFor(all[night], all[day]) ?: return null
                val time = WakeAlarm.storedTime(context, day) ?: AlarmSettings.wakeTime(context, kind)
                if (AlarmScheduler.triggerMillis(day, time) <= now) return null
                return WidgetWakePill(day, time, on = true)
            }
            val shiftRows = all.filterKeys { !it.isBefore(today) }
                .toSortedMap()
                .mapNotNull { (date, shift) ->
                    if (shift.type == ShiftType.OFF || !AlarmSettings.isEnabled(context, shift.type)) return@mapNotNull null
                    val time = stored[date]?.takeIf { it.type == shift.type }?.time
                        ?: AlarmSettings.timeOf(context, shift.type) ?: return@mapNotNull null
                    val wake = if (shift.type == ShiftType.NIGHT) wakeAfter(date) else null
                    val passed = AlarmScheduler.triggerMillis(date, time) <= now
                    // 야간 출근 알람이 지났어도, 다음 날 기상 알람이 남아 있으면 그 줄을 계속 보여 준다
                    if (passed && wake == null) return@mapNotNull null
                    WidgetRow(date, shift.type, shift.title, time, on = date !in skipped, wake = wake, passed = passed)
                }

            // 오늘 기상 알람: 어제 NIGHT 줄은 위젯에 없으므로 따로 한 줄로 보여 준다 (켜져 있을 때만)
            val todayWake = wakeAfter(today.minusDays(1))?.let { w ->
                val kind = WakeAlarm.kindFor(all[today.minusDays(1)], all[today])
                WidgetRow(today, ShiftType.OFF, kind?.label ?: "기상 알람", w.time, on = true, wakeOnly = true)
            }
            return (listOfNotNull(todayWake) + shiftRows)
                .sortedBy { if (it.passed) 0L else AlarmScheduler.triggerMillis(it.date, it.time) }
                .take(limit)
        }

        /** 목록 위젯 그리기 (3개·4개 공용) */
        internal fun renderList(
            context: Context, manager: AppWidgetManager, ids: IntArray,
            layout: Int, rowIds: List<IntArray>,
            receiver: Class<*>, toggleAction: String,
            openCode: Int, toggleBase: Int, wakeBase: Int, limit: Int,
        ) {
            val rows = upcoming(context, limit)
            val views = RemoteViews(context.packageName, layout)

            rowIds.forEachIndexed { i, r ->
                val row = rows.getOrNull(i)
                if (row == null) {
                    views.setViewVisibility(r[0], View.GONE)
                    return@forEachIndexed
                }
                views.setViewVisibility(r[0], View.VISIBLE)
                views.setImageViewResource(
                    r[1],
                    if (row.type == ShiftType.NIGHT) R.drawable.ic_widget_moon else R.drawable.ic_widget_sun,
                )
                views.setTextViewText(r[2], row.time.hm())
                views.setTextViewText(r[3], row.title)
                views.setTextViewText(r[4], "${row.date.monthValue}월 ${row.date.dayOfMonth}일 (${row.date.dowKo()})")

                // 꺼진 알람은 글자를 흐리게
                val main = if (row.on) Color.parseColor("#17233B") else Color.parseColor("#9AA7BC")
                val sub = if (row.on) Color.parseColor("#46536B") else Color.parseColor("#9AA7BC")
                views.setTextColor(r[2], main)
                views.setTextColor(r[3], sub)
                views.setTextColor(r[4], sub)

                views.setTextViewText(r[5], if (row.on) "ON" else "OFF")
                views.setTextColor(r[5], if (row.on) Color.WHITE else Color.parseColor("#63708A"))
                views.setInt(
                    r[5], "setBackgroundResource",
                    when {
                        !row.on -> R.drawable.widget_toggle_off
                        row.wakeOnly -> R.drawable.widget_wake_on   // 기상 알람은 파란 버튼
                        else -> R.drawable.widget_toggle_on
                    },
                )
                views.setContentDescription(
                    r[5],
                    "${row.date.md()} ${if (row.wakeOnly) "기상 " else ""}알람 " + if (row.on) "끄기" else "켜기",
                )

                val toggle = PendingIntent.getBroadcast(
                    context,
                    toggleBase + i,
                    Intent(context, receiver)
                        .setAction(toggleAction)
                        .putExtra(EXTRA_DATE, row.date.toString())
                        .putExtra(EXTRA_WAKE, row.wakeOnly),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(r[5], toggle)
                views.setViewVisibility(r[5], if (row.passed) View.GONE else View.VISIBLE)
                if (row.passed) {
                    views.setTextColor(r[2], Color.parseColor("#9AA7BC"))
                    views.setTextViewText(r[4], "${row.date.monthValue}월 ${row.date.dayOfMonth}일 (${row.date.dowKo()}) · 근무 중")
                }

                // NIGHT 줄: 다음 날 기상 알람 ON / OFF.
                // 알약이 야간 줄에 붙어 있어도 날짜는 실제로 깨는 날(다음 날)로 적는다 — 앱 목록 표시와 일치.
                val w = row.wake
                if (w == null) {
                    views.setViewVisibility(r[6], View.GONE)
                } else {
                    views.setViewVisibility(r[6], View.VISIBLE)
                    views.setTextViewText(
                        r[6],
                        "기상 ${w.date.monthValue}/${w.date.dayOfMonth}(${w.date.dowKo()})\n" +
                            "${w.time.hm()} ${if (w.on) "ON" else "OFF"}",
                    )
                    views.setTextColor(r[6], if (w.on) Color.WHITE else Color.parseColor("#63708A"))
                    views.setInt(
                        r[6], "setBackgroundResource",
                        if (w.on) R.drawable.widget_wake_on else R.drawable.widget_toggle_off,
                    )
                    views.setContentDescription(
                        r[6], "${w.date.md()} 기상 알람 " + if (w.on) "끄기" else "켜기",
                    )
                    views.setOnClickPendingIntent(
                        r[6],
                        PendingIntent.getBroadcast(
                            context,
                            wakeBase + i,
                            Intent(context, receiver)
                                .setAction(toggleAction)
                                .putExtra(EXTRA_DATE, w.date.toString())
                                .putExtra(EXTRA_WAKE, true),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        ),
                    )
                }
            }
            views.setViewVisibility(R.id.widgetEmpty, if (rows.isEmpty()) View.VISIBLE else View.GONE)

            val open = PendingIntent.getActivity(
                context,
                openCode,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
            manager.updateAppWidget(ids, views)
        }
    }
}

/** 홈 화면 위젯 (큰): 다가오는 알람 최대 4개. 3개짜리(ShiftWidget)와 표시·동작은 같다 */
class ShiftWidget4 : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE4) {
            val pending = goAsync()
            ShiftWidget.handleToggle(context, intent) { pending.finish() }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private val ROWS = listOf(
            intArrayOf(R.id.row1, R.id.row1Icon, R.id.row1Time, R.id.row1Label, R.id.row1Date, R.id.row1Toggle, R.id.row1Wake),
            intArrayOf(R.id.row2, R.id.row2Icon, R.id.row2Time, R.id.row2Label, R.id.row2Date, R.id.row2Toggle, R.id.row2Wake),
            intArrayOf(R.id.row3, R.id.row3Icon, R.id.row3Time, R.id.row3Label, R.id.row3Date, R.id.row3Toggle, R.id.row3Wake),
            intArrayOf(R.id.row4, R.id.row4Icon, R.id.row4Time, R.id.row4Label, R.id.row4Date, R.id.row4Toggle, R.id.row4Wake),
        )

        fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            ShiftWidget.renderList(
                context, manager, ids,
                layout = R.layout.widget_alarms4, rowIds = ROWS,
                receiver = ShiftWidget4::class.java, toggleAction = ACTION_TOGGLE4,
                openCode = 9002, toggleBase = 9500, wakeBase = 9600, limit = ROWS.size,
            )
        }
    }
}
