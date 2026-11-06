package com.example.shiftalarm

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.time.LocalTime

/** 알람 시간 설정 화면 */
class SettingsActivity : AppCompatActivity() {

    // 시간 선택창에서 고른 값. "저장하기"를 눌러야 실제로 저장된다.
    private lateinit var draftDay: LocalTime
    private lateinit var draftNight: LocalTime

    private lateinit var dayCard: View
    private lateinit var nightCard: View
    private lateinit var saveNote: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "알람 설정"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }

        dayCard = findViewById(R.id.dayCard)
        nightCard = findViewById(R.id.nightCard)
        saveNote = findViewById(R.id.saveNote)

        setupCard(dayCard, ShiftType.DAY, "DAY 알람")
        setupCard(nightCard, ShiftType.NIGHT, "NIGHT 알람")

        draftDay = AlarmSettings.dayTime(this)
        draftNight = AlarmSettings.nightTime(this)
        renderTimes()

        setupSwitches()

        dayCard.findViewById<View>(R.id.timeChange).setOnClickListener { pickTime(isDay = true) }
        nightCard.findViewById<View>(R.id.timeChange).setOnClickListener { pickTime(isDay = false) }
        findViewById<View>(R.id.saveButton).setOnClickListener { saveTimes() }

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

    // ---------- 알람 켜기 / 끄기 ----------

    private lateinit var allSwitch: MaterialSwitch
    private lateinit var daySwitch: MaterialSwitch
    private lateinit var nightSwitch: MaterialSwitch

    private fun setupSwitches() {
        allSwitch = findViewById(R.id.allSwitch)
        daySwitch = findViewById(R.id.daySwitch)
        nightSwitch = findViewById(R.id.nightSwitch)
        val brown = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(color(R.color.brown), color(R.color.line)),
        )
        listOf(allSwitch, daySwitch, nightSwitch).forEach { it.trackTintList = brown }

        allSwitch.isChecked = AlarmSettings.allOn(this)
        daySwitch.isChecked = AlarmSettings.dayOn(this)
        nightSwitch.isChecked = AlarmSettings.nightOn(this)
        renderSwitches()

        // 스위치는 "저장하기" 없이 바로 적용된다
        allSwitch.setOnCheckedChangeListener { _, on ->
            AlarmSettings.setAllOn(this, on)
            applySwitch(if (on) "모든 알람을 켰어요" else "모든 알람을 껐어요. 예약된 알람도 지웠어요")
        }
        daySwitch.setOnCheckedChangeListener { _, on ->
            AlarmSettings.setDayOn(this, on)
            applySwitch(if (on) "DAY 알람을 켰어요" else "DAY 알람을 껐어요. 예약된 주간 알람도 지웠어요")
        }
        nightSwitch.setOnCheckedChangeListener { _, on ->
            AlarmSettings.setNightOn(this, on)
            applySwitch(if (on) "NIGHT 알람을 켰어요" else "NIGHT 알람을 껐어요. 예약된 야간 알람도 지웠어요")
        }
    }

    private fun applySwitch(message: String) {
        renderSwitches()
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread { runCatching { ShiftSync.sync(app) } }.start()
    }

    /** 전체가 꺼지면 DAY·NIGHT 스위치와 시간 카드를 흐리게 */
    private fun renderSwitches() {
        val all = AlarmSettings.allOn(this)
        daySwitch.isEnabled = all
        nightSwitch.isEnabled = all
        findViewById<TextView>(R.id.allSub).text =
            if (all) "DAY · NIGHT 알람 모두" else "꺼져 있어요. 어떤 알람도 울리지 않아요"
        dayCard.alpha = if (AlarmSettings.isEnabled(this, ShiftType.DAY)) 1f else 0.45f
        nightCard.alpha = if (AlarmSettings.isEnabled(this, ShiftType.NIGHT)) 1f else 0.45f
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
}
