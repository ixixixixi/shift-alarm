package com.example.shiftalarm

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.time.LocalTime

/** 알람 시간 설정과 테스트 알람 화면 */
class SettingsActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            renderTest()
            handler.postDelayed(this, 500L)
        }
    }

    // 시간 선택창에서 고른 값. "저장하기"를 눌러야 실제로 저장된다.
    private lateinit var draftDay: LocalTime
    private lateinit var draftNight: LocalTime

    private lateinit var dayCard: View
    private lateinit var nightCard: View
    private lateinit var saveNote: TextView
    private lateinit var testIcon: ImageView
    private lateinit var testState: TextView
    private lateinit var testBig: TextView
    private lateinit var testSub: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "알람 설정"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }

        dayCard = findViewById(R.id.dayCard)
        nightCard = findViewById(R.id.nightCard)
        saveNote = findViewById(R.id.saveNote)
        testIcon = findViewById(R.id.testIcon)
        testState = findViewById(R.id.testState)
        testBig = findViewById(R.id.testBig)
        testSub = findViewById(R.id.testSub)

        setupCard(dayCard, ShiftType.DAY, "DAY 알람")
        setupCard(nightCard, ShiftType.NIGHT, "NIGHT 알람")

        draftDay = AlarmSettings.dayTime(this)
        draftNight = AlarmSettings.nightTime(this)
        renderTimes()

        dayCard.findViewById<View>(R.id.timeChange).setOnClickListener { pickTime(isDay = true) }
        nightCard.findViewById<View>(R.id.timeChange).setOnClickListener { pickTime(isDay = false) }
        findViewById<View>(R.id.saveButton).setOnClickListener { saveTimes() }

        findViewById<View>(R.id.test5Button).setOnClickListener { startTest(5) }
        findViewById<View>(R.id.test10Button).setOnClickListener { startTest(10) }
        findViewById<View>(R.id.test30Button).setOnClickListener { startTest(30) }
        findViewById<View>(R.id.testCancelButton).setOnClickListener {
            TestAlarm.cancel(this)
            renderTest()
        }
    }

    override fun onResume() {
        super.onResume()
        loadCalendars()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun setupCard(card: View, type: ShiftType, label: String) {
        card.findViewById<View>(R.id.timeTile).backgroundTintList =
            ColorStateList.valueOf(color(ShiftLook.tint(type)))
        card.findViewById<ImageView>(R.id.timeIcon).apply {
            setImageResource(ShiftLook.icon(type))
            imageTintList = ColorStateList.valueOf(color(ShiftLook.fg(type)))
        }
        card.findViewById<TextView>(R.id.timeLabel).text = label
    }

    // ---------- 근무표 캘린더 ----------

    /** 캘린더 목록과 각 캘린더에서 찾은 근무 일정 수를 읽어 고르기 목록을 만든다 */
    private fun loadCalendars() {
        val group = findViewById<RadioGroup>(R.id.calendarGroup)
        val app = applicationContext
        Thread {
            val today = java.time.LocalDate.now()
            val to = today.plusDays(ShiftSync.DAYS_AHEAD)
            val calendars = ShiftCalendar.calendars(app)
            val allCount = ShiftCalendar.readShifts(app, today, to, calendarId = null).size
            val counts = calendars.associate { it.id to ShiftCalendar.readShifts(app, today, to, it.id).size }
            val chosen = CalendarChoice.get(app)
            runOnUiThread { buildCalendarList(group, calendars, counts, allCount, chosen) }
        }.start()
    }

    private fun buildCalendarList(
        group: RadioGroup,
        calendars: List<CalendarInfo>,
        counts: Map<Long, Int>,
        allCount: Int,
        chosen: Long?,
    ) {
        group.setOnCheckedChangeListener(null)
        group.removeAllViews()
        if (!ShiftCalendar.hasPermission(this)) {
            group.addView(TextView(this).apply {
                text = "캘린더 권한을 허용하면 목록이 나와요"
                setTextColor(color(R.color.muted))
            })
            return
        }

        val idOf = mutableMapOf<Int, Long?>()
        fun add(label: String, sub: String, calendarId: Long?) {
            val button = RadioButton(this).apply {
                id = View.generateViewId()
                text = "$label\n$sub"
                textSize = 15f
                setTextColor(color(R.color.ink))
                buttonTintList = ColorStateList.valueOf(color(R.color.brown))
                minHeight = (52 * resources.displayMetrics.density).toInt()
                setPadding(paddingLeft + 8, 12, paddingRight, 12)
            }
            idOf[button.id] = calendarId
            group.addView(button)
            if (calendarId == chosen) group.check(button.id)
        }

        add("모든 캘린더", "근무 일정 ${allCount}일", null)
        // 근무 일정이 있는 캘린더를 위로
        for (cal in calendars.sortedByDescending { counts[it.id] ?: 0 }) {
            val n = counts[cal.id] ?: 0
            add(cal.name, "${cal.source} · " + if (n > 0) "근무 일정 ${n}일" else "근무 일정 없음", cal.id)
        }

        group.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId !in idOf) return@setOnCheckedChangeListener
            val picked = idOf[checkedId]
            CalendarChoice.set(this, picked)
            Toast.makeText(this, "근무표 캘린더를 바꿨어요. 알람을 다시 맞출게요", Toast.LENGTH_SHORT).show()
            val app = applicationContext
            Thread { runCatching { ShiftSync.sync(app) } }.start()
        }
    }

    // ---------- 알람 시간 ----------

    private fun pickTime(isDay: Boolean) {
        val current = if (isDay) draftDay else draftNight
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(current.hour)
            .setMinute(current.minute)
            .setTitleText(if (isDay) "DAY 알람 시간" else "NIGHT 알람 시간")
            .build()
        picker.addOnPositiveButtonClickListener {
            val picked = LocalTime.of(picker.hour, picker.minute)
            if (isDay) draftDay = picked else draftNight = picked
            renderTimes()
        }
        picker.show(supportFragmentManager, if (isDay) "day_picker" else "night_picker")
    }

    private fun renderTimes() {
        dayCard.findViewById<TextView>(R.id.timeValue).text = draftDay.hm()
        nightCard.findViewById<TextView>(R.id.timeValue).text = draftNight.hm()
        val unsaved = draftDay != AlarmSettings.dayTime(this) || draftNight != AlarmSettings.nightTime(this)
        if (unsaved) {
            saveNote.text = "아직 저장하지 않았어요. \"저장하기\"를 눌러야 적용돼요."
            saveNote.setTextColor(color(R.color.brown))
        } else {
            saveNote.text = "저장하면 이미 등록된 알람도 새 시간으로 바로 바뀌어요."
            saveNote.setTextColor(color(R.color.muted))
        }
    }

    /** 저장 후 바로 재동기화. 이미 등록된 알람도 새 시간으로 다시 걸린다. */
    private fun saveTimes() {
        AlarmSettings.save(this, draftDay, draftNight)
        renderTimes()
        Toast.makeText(this, "저장했어요. 알람을 새 시간으로 맞출게요", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread { runCatching { ShiftSync.sync(app) } }.start()
    }

    // ---------- 테스트 알람 ----------

    private fun startTest(seconds: Int) {
        TestAlarm.schedule(this, seconds)
        renderTest()
    }

    private fun renderTest() {
        val s = TestAlarm.state(this)
        val now = System.currentTimeMillis()
        val ringSec = s.ringMs / 1000

        data class View4(val icon: Int?, val iconColor: Int, val state: String, val big: String, val sub: String)

        val v = when (s.status) {
            TestState.Status.IDLE -> View4(
                null, R.color.muted, "아직 테스트하지 않았어요", "테스트 준비",
                "아래 버튼을 누르면 그 시간 뒤에 울려요",
            )
            TestState.Status.SCHEDULED -> {
                val left = maxOf(0L, (s.triggerAt - now + 999) / 1000)
                View4(
                    R.drawable.ic_check, R.color.ok_fg, "예약됨 · ${s.label}",
                    if (left > 0) "남은 시간 ${left}초" else "곧 울려요",
                    "${s.triggerAt.clock("HH:mm:ss")} 실행 · ${ringSec}초 동안 울려요",
                )
            }
            TestState.Status.RINGING -> {
                val left = maxOf(0L, (s.ringStartedAt + s.ringMs - now + 999) / 1000)
                View4(
                    R.drawable.ic_bell, R.color.brown, "울리는 중 · ${s.label}",
                    "자동 종료까지 ${left}초", "알람 화면에서 바로 끌 수 있어요",
                )
            }
            TestState.Status.SUCCESS -> View4(
                R.drawable.ic_check, R.color.ok_fg, "마지막 테스트 성공",
                s.lastSuccessAt.clock("HH:mm:ss"), "끝까지 잘 울렸어요",
            )
            TestState.Status.CANCELLED -> View4(
                R.drawable.ic_x, R.color.muted, "테스트 취소됨", "테스트 준비",
                "아래 버튼을 누르면 그 시간 뒤에 울려요",
            )
        }

        if (v.icon == null) {
            testIcon.visibility = View.GONE
        } else {
            testIcon.visibility = View.VISIBLE
            testIcon.setImageResource(v.icon)
            testIcon.imageTintList = ColorStateList.valueOf(color(v.iconColor))
        }
        testState.text = v.state
        testState.setTextColor(color(if (v.icon == null) R.color.muted else v.iconColor))
        testBig.text = v.big
        testSub.text = v.sub
    }
}
