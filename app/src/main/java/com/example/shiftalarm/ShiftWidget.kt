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

/** 위젯 한 줄. 기상 알람은 야간 줄 아래에 따로 한 줄로 나온다 (wakeOnly = 이 줄이 기상 알람 줄) */
internal class WidgetRow(
    val date: LocalDate, val type: ShiftType, val title: String, val time: LocalTime, val on: Boolean,
    val passed: Boolean = false,  // 근무 알람은 이미 울림 (기상 알람만 남음)
    val wakeOnly: Boolean = false, // 기상 알람 줄 (ON/OFF가 그날 기상 알람을 끈다)
)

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

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle,
    ) {
        render(context, manager, intArrayOf(id))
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
                layout = R.layout.widget_alarms, layoutCompact = R.layout.widget_alarms_compact, rowIds = ROWS,
                receiver = ShiftWidget::class.java, toggleAction = ACTION_TOGGLE,
                openCode = 9001, toggleBase = 9100, limit = ROWS.size,
            )
        }

        /** 다가오는 근무 알람: 캘린더 기준, 설정에서 켠 종류만. 건너뛴 날은 OFF로 보여 준다.
         *  기상 알람은 야간 줄 아래에 따로 한 줄로 붙는다. 켜져 있을 때만 보이고, 끄면 줄이 사라진다
         *  (다시 켜는 것은 앱 안에서만 한다). */
        internal fun upcoming(context: Context, limit: Int): List<WidgetRow> {
            val today = LocalDate.now()
            val now = System.currentTimeMillis()
            val stored = AlarmStore.all(context)
            val skipped = SkipStore.all(context)
            val all = ShiftCalendar.readShifts(context, today.minusDays(1), today.plusDays(ShiftSync.DAYS_AHEAD))

            // 그날 기상 알람 줄 (꺼져 있거나 울릴 시각이 지났으면 null — 켜진 것만 보인다)
            fun wakeRow(date: LocalDate): WidgetRow? {
                val kind = WakeAlarm.kindFor(all[date.minusDays(1)], all[date]) ?: return null
                if (!WakeAlarm.isActive(context, date)) return null
                val time = WakeAlarm.displayTime(context, date, kind)
                if (AlarmScheduler.triggerMillis(date, time) <= now) return null
                return WidgetRow(date, ShiftType.OFF, "기상알람", time, on = true, wakeOnly = true)
            }

            // (근무 줄 + 그 아래 기상 줄) 묶음 단위로 만든 뒤 시간순으로 펼친다
            val units = mutableListOf<List<WidgetRow>>()
            // 오늘 기상 알람: 어제 NIGHT 줄이 목록에 없으므로 따로 한 묶음 (켜져 있을 때만)
            wakeRow(today)?.let { units += listOf(it) }
            val sorted = all.filterKeys { !it.isBefore(today) }.toSortedMap()
            for ((date, shift) in sorted) {
                if (shift.type == ShiftType.OFF || !AlarmSettings.isEnabled(context, shift.type)) continue
                val time = stored[date]?.takeIf { it.type == shift.type }?.time
                    ?: AlarmSettings.timeOf(context, shift.type) ?: continue
                val wake = if (shift.type == ShiftType.NIGHT) wakeRow(date.plusDays(1)) else null
                val passed = AlarmScheduler.triggerMillis(date, time) <= now
                // 야간 출근 알람이 지났어도, 다음 날 기상 알람이 남아 있으면 그 줄을 계속 보여 준다
                if (passed && wake == null) continue
                val row = WidgetRow(date, shift.type, shift.title, time, on = date !in skipped, passed = passed)
                units += if (wake != null) listOf(row, wake) else listOf(row)
            }
            return units
                .sortedBy { u -> if (u.first().passed) 0L else AlarmScheduler.triggerMillis(u.first().date, u.first().time) }
                .flatten()
                .take(limit)
        }

        /** 목록 위젯 그리기 (3개·4개 공용) */
        internal fun renderList(
            context: Context, manager: AppWidgetManager, ids: IntArray,
            layout: Int, layoutCompact: Int, rowIds: List<IntArray>,
            receiver: Class<*>, toggleAction: String,
            openCode: Int, toggleBase: Int, limit: Int,
        ) {
            val rows = upcoming(context, limit)
            // 폭이 좁은 위젯은 작은 모양으로 그려서 오른쪽이 잘리지 않게 한다
            val byLayout = ids.groupBy { id ->
                val w = runCatching {
                    manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                }.getOrDefault(0)
                if (w in 1 until 300) layoutCompact else layout
            }
            for ((lay, bucket) in byLayout) {
                val views = RemoteViews(context.packageName, lay)
                fillRows(views, rows, rowIds, context, receiver, toggleAction, openCode, toggleBase)
                manager.updateAppWidget(bucket.toIntArray(), views)
            }
        }

        /** 한 모양(레이아웃)에 행 내용을 채운다 */
        private fun fillRows(
            views: RemoteViews, rows: List<WidgetRow>, rowIds: List<IntArray>,
            context: Context, receiver: Class<*>, toggleAction: String,
            openCode: Int, toggleBase: Int,
        ) {

            rowIds.forEachIndexed { i, r ->
                val row = rows.getOrNull(i)
                if (row == null) {
                    views.setViewVisibility(r[0], View.GONE)
                    return@forEachIndexed
                }
                views.setViewVisibility(r[0], View.VISIBLE)
                views.setImageViewResource(
                    r[1],
                    when {
                        row.wakeOnly -> R.drawable.ic_widget_alarm_brown
                        row.type == ShiftType.NIGHT -> R.drawable.ic_widget_moon
                        else -> R.drawable.ic_widget_sun
                    },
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
            }

            views.setViewVisibility(R.id.widgetEmpty, if (rows.isEmpty()) View.VISIBLE else View.GONE)

            val open = PendingIntent.getActivity(
                context,
                openCode,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widgetRoot, open)
        }
    }
}

/** 홈 화면 위젯 (큰): 다가오는 알람 최대 4개. 3개짜리(ShiftWidget)와 표시·동작은 같다 */
class ShiftWidget4 : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle,
    ) {
        render(context, manager, intArrayOf(id))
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
            intArrayOf(R.id.row1, R.id.row1Icon, R.id.row1Time, R.id.row1Label, R.id.row1Date, R.id.row1Toggle),
            intArrayOf(R.id.row2, R.id.row2Icon, R.id.row2Time, R.id.row2Label, R.id.row2Date, R.id.row2Toggle),
            intArrayOf(R.id.row3, R.id.row3Icon, R.id.row3Time, R.id.row3Label, R.id.row3Date, R.id.row3Toggle),
            intArrayOf(R.id.row4, R.id.row4Icon, R.id.row4Time, R.id.row4Label, R.id.row4Date, R.id.row4Toggle),
        )

        fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            ShiftWidget.renderList(
                context, manager, ids,
                layout = R.layout.widget_alarms4, layoutCompact = R.layout.widget_alarms4_compact, rowIds = ROWS,
                receiver = ShiftWidget4::class.java, toggleAction = ACTION_TOGGLE4,
                openCode = 9002, toggleBase = 9500, limit = ROWS.size,
            )
        }
    }
}
