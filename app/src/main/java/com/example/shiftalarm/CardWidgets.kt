package com.example.shiftalarm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * 알람 하나를 크게 보여 주는 카드형 위젯 공용 부품.
 * 위젯 크기에 따라 2x1 / 2x2 / 가로형(4x1 이상) / 큰형(4x2 이상) 모양을 고른다.
 */
object CardWidget {

    private val INK = Color.parseColor("#17233B")
    private val SUB = Color.parseColor("#46536B")
    private val MUTED = Color.parseColor("#63708A")
    private val FADED = Color.parseColor("#9AA7BC")

    enum class Palette(val pill: Int, val box: Int) {
        CREAM(R.drawable.widget_pill, R.drawable.wcard_cream_bg),   // 교대 알람 목록 위젯과 같은 크림색
        BROWN(R.drawable.wcard_brown_pill, R.drawable.wcard_brown_bg),
        DAY(R.drawable.wcard_day_pill, R.drawable.wcard_day_bg),
        NIGHT(R.drawable.wcard_night_pill, R.drawable.wcard_night_bg),
        WAKE(R.drawable.wcard_wake_pill, R.drawable.wcard_wake_bg),
    }

    /** 위젯에 보여 줄 내용 */
    class Card(
        val time: LocalTime?,            // null이면 "알람 없음"
        val line: CharSequence,          // 요일 줄 또는 "11월 13일 (금) · NIGHT"
        val title: String,               // 큰형 위젯 위쪽 제목
        val on: Boolean,
        val palette: Palette,
        val icon: Int,
        val open: Intent,                // 위젯을 누르면 열 화면
        val toggle: Intent?,             // 동그란 버튼을 누르면 보낼 신호 (켜기/끄기)
        val iconDescription: String,
    )

    private enum class Shape(val layout: Int, val pill: Boolean) {
        SMALL(R.layout.widget_daily_small, true),
        SQUARE(R.layout.widget_daily_square, false),
        WIDE(R.layout.widget_daily_wide, true),
        LARGE(R.layout.widget_daily_large, false),
    }

    private fun shapeFor(options: Bundle?): Shape {
        val w = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 0
        val h = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) ?: 0
        val tall = h >= 130
        val wide = w >= 230
        return when {
            tall && wide -> Shape.LARGE
            tall -> Shape.SQUARE
            wide -> Shape.WIDE
            else -> Shape.SMALL
        }
    }

    /** "오전" / "오후" 와 12시간제 "6:00" */
    private fun amPm(t: LocalTime) = if (t.hour < 12) "오전" else "오후"
    private fun twelve(t: LocalTime): String {
        val h = (t.hour % 12).let { if (it == 0) 12 else it }
        return String.format("%d:%02d", h, t.minute)
    }

    fun render(context: Context, manager: AppWidgetManager, id: Int, card: Card, requestBase: Int) {
        val shape = shapeFor(runCatching { manager.getAppWidgetOptions(id) }.getOrNull())
        val v = RemoteViews(context.packageName, shape.layout)
        v.setInt(R.id.dwRoot, "setBackgroundResource", if (shape.pill) card.palette.pill else card.palette.box)

        if (card.time == null) {
            v.setTextViewText(R.id.dwAmPm, "")
            v.setTextViewText(R.id.dwTime, "--:--")
        } else {
            v.setTextViewText(R.id.dwAmPm, amPm(card.time))
            v.setTextViewText(R.id.dwTime, twelve(card.time))
        }
        // 꺼진 알람은 글자를 흐리게
        v.setTextColor(R.id.dwTime, if (card.on) INK else FADED)
        v.setTextColor(R.id.dwAmPm, if (card.on) MUTED else FADED)
        v.setTextColor(R.id.dwDays, if (card.on) SUB else FADED)
        if (shape != Shape.SMALL) v.setTextViewText(R.id.dwDays, card.line)
        if (shape == Shape.LARGE) {
            v.setTextViewText(R.id.dwTitle, card.title)
            v.setTextColor(R.id.dwTitle, INK)
        }

        v.setImageViewResource(R.id.dwIconImg, card.icon)
        v.setInt(
            R.id.dwIcon, "setBackgroundResource",
            if (card.on) R.drawable.widget_icon_bg else R.drawable.wcard_circle_off,
        )
        v.setContentDescription(R.id.dwIcon, card.iconDescription)

        // 원과 나머지 부분: 앱 열기
        val openPi = PendingIntent.getActivity(
            context, requestBase + id % 1000, card.open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.dwRoot, openPi)
        v.setOnClickPendingIntent(R.id.dwIcon, openPi)

        // ON / OFF 버튼: 교대 알람 목록 위젯과 같은 모양
        val toggle = card.toggle
        if (toggle == null) {
            v.setViewVisibility(R.id.dwToggle, View.GONE)
        } else {
            v.setViewVisibility(R.id.dwToggle, View.VISIBLE)
            v.setTextViewText(R.id.dwToggle, if (card.on) "ON" else "OFF")
            v.setTextColor(R.id.dwToggle, if (card.on) Color.WHITE else MUTED)
            v.setInt(
                R.id.dwToggle, "setBackgroundResource",
                if (card.on) R.drawable.widget_toggle_on else R.drawable.widget_toggle_off,
            )
            v.setContentDescription(R.id.dwToggle, card.iconDescription)
            v.setOnClickPendingIntent(
                R.id.dwToggle,
                PendingIntent.getBroadcast(
                    context, requestBase + 500 + id % 1000, toggle,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        manager.updateAppWidget(id, v)
    }

    /** 일 월 화 수 목 금 토 — 고른 요일은 흰색 굵게, 나머지는 흐리게 */
    fun weekLine(days: Set<DayOfWeek>, on: Boolean): CharSequence {
        val order = listOf(
            DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
        )
        val sb = SpannableStringBuilder()
        order.forEachIndexed { i, d ->
            if (i > 0) sb.append(" ")
            val start = sb.length
            sb.append(d.ko())
            val picked = d in days
            val color = when {
                picked && on -> Color.parseColor("#1D47AC")   // 고른 요일: 진한 갈색 굵게
                picked -> FADED
                else -> Color.parseColor("#D5DBE6")           // 안 고른 요일: 흐리게
            }
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(if (picked) Typeface.BOLD else Typeface.NORMAL), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }
}

/** 일상 알람 위젯: 다음에 울릴 일상 알람 하나. 동그란 버튼으로 켜기/끄기 */
class DailyWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        draw(context, manager, id)   // 크기를 바꾸면 모양도 바꾼다
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { setChoice(context, it, AUTO) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            val id = intent.getIntExtra(DailyAlarms.EXTRA_ID, -1)
            DailyAlarms.get(context, id)?.let { DailyAlarms.setEnabled(context, id, !it.enabled) }
            updateAll(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val ACTION_TOGGLE = "com.example.shiftalarm.DAILY_WIDGET_TOGGLE"
        const val AUTO = 0
        private const val MAP = "daily_widget_map"

        /** 위젯마다 보여 줄 알람 (알람 id, 0이면 "가장 먼저 울릴 알람") */
        fun choice(context: Context, widgetId: Int): Int =
            context.getSharedPreferences(MAP, Context.MODE_PRIVATE).getInt(widgetId.toString(), AUTO)

        fun setChoice(context: Context, widgetId: Int, alarmId: Int) {
            val p = context.getSharedPreferences(MAP, Context.MODE_PRIVATE).edit()
            if (alarmId == AUTO) p.remove(widgetId.toString()) else p.putInt(widgetId.toString(), alarmId)
            p.apply()
        }

        fun draw(context: Context, widgetId: Int) {
            runCatching { draw(context, AppWidgetManager.getInstance(context), widgetId) }
        }

        fun updateAll(context: Context) {
            runCatching {
                val m = AppWidgetManager.getInstance(context)
                m.getAppWidgetIds(ComponentName(context, DailyWidget::class.java)).forEach { draw(context, m, it) }
            }
        }

        /** 이 위젯에 고른 알람. 고르지 않았거나 지워졌으면 켜진 알람 중 가장 먼저 울릴 것 */
        private fun pick(context: Context, widgetId: Int): DailyAlarm? {
            val all = DailyAlarms.all(context)
            all.firstOrNull { it.id == choice(context, widgetId) }?.let { return it }
            val now = LocalDateTime.now()
            return all.filter { it.enabled }.minByOrNull { it.nextAt(now) } ?: all.firstOrNull()
        }

        private fun draw(context: Context, m: AppWidgetManager, id: Int) {
            val a = pick(context, id)
            val open = Intent(context, DailyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val card = if (a == null) {
                CardWidget.Card(
                    null, "＋ 눌러서 알람 만들기", "일상 알람", false, CardWidget.Palette.CREAM,
                    R.drawable.ic_widget_alarm_brown, open, null, "일상 알람 만들기",
                )
            } else {
                val line = if (a.repeating) CardWidget.weekLine(a.days, a.enabled) else a.repeatText()
                CardWidget.Card(
                    a.time, line, a.label.ifBlank { "일상 알람" }, a.enabled, CardWidget.Palette.CREAM,
                    R.drawable.ic_widget_alarm_brown, open,
                    Intent(context, DailyWidget::class.java).setAction(ACTION_TOGGLE).putExtra(DailyAlarms.EXTRA_ID, a.id),
                    "${a.time.hm()} 알람 " + if (a.enabled) "끄기" else "켜기",
                )
            }
            CardWidget.render(context, m, id, card, 9300)
        }
    }
}

/** 교대 알람 카드 위젯: 다음 근무(또는 야간 후 기상) 알람 하나. 동그란 버튼으로 그날만 끄기/켜기 */
class ShiftNextWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { draw(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        draw(context, manager, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            val date = runCatching { LocalDate.parse(intent.getStringExtra(EXTRA_DATE)) }.getOrNull() ?: return
            val wake = intent.getBooleanExtra(EXTRA_WAKE, false)
            val pending = goAsync()
            val app = context.applicationContext
            Thread {
                try {
                    if (wake) {
                        WakeAlarm.setActive(app, date, !WakeAlarm.isActive(app, date))
                        ShiftSync.sync(app)
                    } else if (SkipStore.isSkipped(app, date)) {
                        AlarmSkip.unskip(app, date)
                    } else {
                        AlarmSkip.skip(app, date)
                    }
                    ShiftWidget.updateAll(app)
                } finally {
                    pending.finish()
                }
            }.start()
            return
        }
        super.onReceive(context, intent)
    }

    private class Next(val date: LocalDate, val time: LocalTime, val type: ShiftType?, val title: String, val on: Boolean)

    companion object {
        private const val ACTION_TOGGLE = "com.example.shiftalarm.NEXT_WIDGET_TOGGLE"
        private const val EXTRA_DATE = "date"
        private const val EXTRA_WAKE = "wake"

        fun updateAll(context: Context) {
            runCatching {
                val m = AppWidgetManager.getInstance(context)
                m.getAppWidgetIds(ComponentName(context, ShiftNextWidget::class.java)).forEach { draw(context, m, it) }
            }
        }

        /** 가장 먼저 울릴 근무 알람 또는 기상 알람 (그날만 끈 근무 알람도 보여 줘서 다시 켤 수 있게) */
        private fun next(context: Context): Next? {
            val today = LocalDate.now()
            val now = System.currentTimeMillis()
            val shifts = ShiftCalendar.readShifts(context, today.minusDays(1), today.plusDays(ShiftSync.DAYS_AHEAD))
            val stored = AlarmStore.all(context)
            val list = mutableListOf<Pair<Long, Next>>()
            for ((date, s) in shifts) {
                if (date.isBefore(today)) continue
                if (s.type != ShiftType.OFF && AlarmSettings.isEnabled(context, s.type)) {
                    val t = stored[date]?.takeIf { it.type == s.type }?.time ?: AlarmSettings.timeOf(context, s.type)
                    if (t != null) {
                        val at = AlarmScheduler.triggerMillis(date, t)
                        if (at > now) list += at to Next(date, t, s.type, s.title, !SkipStore.isSkipped(context, date))
                    }
                }
                val kind = WakeAlarm.kindFor(shifts[date.minusDays(1)], s)
                if (kind != null && WakeAlarm.isActive(context, date)) {
                    val t = WakeAlarm.customTime(context, date) ?: WakeAlarm.storedTime(context, date) ?: AlarmSettings.wakeTime(context)
                    val at = AlarmScheduler.triggerMillis(date, t)
                    if (at > now) list += at to Next(date, t, null, kind.label, true)
                }
            }
            // 일정이 없는 날의 기상 알람 (어제 NIGHT, 오늘 캘린더 비어 있음)
            for (d in 0..ShiftSync.DAYS_AHEAD) {
                val date = today.plusDays(d)
                if (shifts.containsKey(date)) continue
                val kind = WakeAlarm.kindFor(shifts[date.minusDays(1)], null) ?: continue
                if (!WakeAlarm.isActive(context, date)) continue
                val t = WakeAlarm.customTime(context, date) ?: WakeAlarm.storedTime(context, date) ?: AlarmSettings.wakeTime(context)
                val at = AlarmScheduler.triggerMillis(date, t)
                if (at > now) list += at to Next(date, t, null, kind.label, true)
            }
            return list.minByOrNull { it.first }?.second
        }

        private fun draw(context: Context, m: AppWidgetManager, id: Int) {
            val n = next(context)
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val card = if (n == null) {
                CardWidget.Card(
                    null, "예약된 근무 알람이 없어요", "다음 근무 알람", false, CardWidget.Palette.CREAM,
                    R.drawable.ic_widget_alarm_brown, open, null, "앱 열기",
                )
            } else {
                val wake = n.type == null
                val palette = CardWidget.Palette.CREAM   // 교대 알람 목록 위젯과 같은 크림색 (종류는 아이콘으로 구분)
                val icon = when (n.type) {
                    ShiftType.DAY -> R.drawable.ic_widget_sun
                    ShiftType.NIGHT -> R.drawable.ic_widget_moon
                    else -> R.drawable.ic_widget_alarm_brown
                }
                val line = "${n.date.monthValue}월 ${n.date.dayOfMonth}일 (${n.date.dowKo()}) · ${n.title}" +
                    if (n.on) "" else " · 꺼짐"
                CardWidget.Card(
                    n.time, line, if (wake) "야간 후 기상" else "다음 근무 알람", n.on, palette, icon, open,
                    Intent(context, ShiftNextWidget::class.java).setAction(ACTION_TOGGLE)
                        .putExtra(EXTRA_DATE, n.date.toString()).putExtra(EXTRA_WAKE, wake),
                    "${n.date.md()} ${n.title} 알람 " + if (n.on) "끄기" else "켜기",
                )
            }
            CardWidget.render(context, m, id, card, 9600)
        }
    }
}
