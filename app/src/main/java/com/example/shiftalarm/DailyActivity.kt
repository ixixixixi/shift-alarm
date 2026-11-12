package com.example.shiftalarm

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** 일상 알람 목록: 근무표와 상관없이 자유롭게 만드는 알람 */
class DailyActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daily)
        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "일상 알람"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        list = findViewById(R.id.dailyList)
        empty = findViewById(R.id.dailyEmpty)
        findViewById<View>(R.id.dailyAdd).setOnClickListener {
            startActivity(Intent(this, DailyEditActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)

    /** 맨 위 "일상 알람 전체" 스위치: 하나라도 켜져 있으면 켜짐 */
    private fun renderAll(alarms: List<DailyAlarm>) {
        val sw = findViewById<MaterialSwitch>(R.id.dailyAllSwitch)
        val onCount = alarms.count { it.enabled }
        sw.setOnCheckedChangeListener(null)
        sw.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(color(R.color.brown), color(R.color.line)),
        )
        sw.isEnabled = alarms.isNotEmpty()
        sw.isChecked = onCount > 0
        findViewById<TextView>(R.id.dailyAllSub).text = when {
            alarms.isEmpty() -> "아직 만든 알람이 없어요"
            onCount == 0 -> "모두 꺼져 있어요. 켜면 전부 다시 울려요"
            else -> "${alarms.size}개 중 ${onCount}개 켜짐 · 끄면 전부 꺼져요"
        }
        sw.setOnCheckedChangeListener { _, on ->
            DailyAlarms.setAllEnabled(this, on)
            Toast.makeText(this, if (on) "일상 알람을 모두 켰어요" else "일상 알람을 모두 껐어요", Toast.LENGTH_SHORT).show()
            render()
        }
    }

    private fun render() {
        val alarms = DailyAlarms.all(this)
        renderAll(alarms)
        list.removeAllViews()
        empty.visibility = if (alarms.isEmpty()) View.VISIBLE else View.GONE
        val track = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(color(R.color.brown), color(R.color.line)),
        )
        alarms.forEachIndexed { i, a ->
            val v = LayoutInflater.from(this).inflate(R.layout.item_daily, list, false)
            v.findViewById<View>(R.id.dailyDivider).visibility = if (i == 0) View.GONE else View.VISIBLE
            v.findViewById<TextView>(R.id.dailyLabel).apply {
                text = a.label
                visibility = if (a.label.isBlank()) View.GONE else View.VISIBLE
            }
            v.findViewById<TextView>(R.id.dailyTime).apply {
                text = a.time.hm()
                setTextColor(color(if (a.enabled) R.color.ink else R.color.chev))
            }
            v.findViewById<TextView>(R.id.dailyRepeat).text = a.repeatText()
            v.findViewById<MaterialSwitch>(R.id.dailySwitch).apply {
                trackTintList = track
                isChecked = a.enabled
                contentDescription = "${a.time.hm()} 알람 켜기"
                setOnCheckedChangeListener { _, on ->
                    DailyAlarms.setEnabled(this@DailyActivity, a.id, on)
                    val updated = DailyAlarms.get(this@DailyActivity, a.id)
                    Toast.makeText(
                        this@DailyActivity,
                        if (on && updated != null) "${updated.repeatText()} ${a.time.hm()}에 울려요" else "알람을 껐어요",
                        Toast.LENGTH_SHORT,
                    ).show()
                    render()
                }
            }
            v.findViewById<View>(R.id.dailyRow).setOnClickListener {
                startActivity(Intent(this, DailyEditActivity::class.java).putExtra(DailyAlarms.EXTRA_ID, a.id))
            }
            list.addView(v)
        }
    }
}

/** 일상 알람 만들기 / 고치기 */
class DailyEditActivity : AppCompatActivity() {

    private var id = -1
    private var time: LocalTime = LocalTime.of(7, 0)
    private val days = mutableSetOf<DayOfWeek>()
    private var sound = ""
    private var fixedDate: LocalDate? = null   // 날짜 지정 모드 (주간 줄에서 날짜를 눌러 들어온 경우)
    private val dayButtons = mutableMapOf<DayOfWeek, AppCompatButton>()

    private lateinit var timeText: TextView
    private lateinit var repeatText: TextView
    private lateinit var label: EditText
    private lateinit var soundRow: View

    // 일요일부터 (휴대폰 시계 앱과 같은 순서)
    private val order = listOf(
        DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
    )

    private val ringtoneLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            sound = uri?.toString().orEmpty()
            renderSound()
        }

    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            sound = uri.toString()
            renderSound()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_daily_edit)

        id = intent.getIntExtra(DailyAlarms.EXTRA_ID, -1)
        val existing = DailyAlarms.get(this, id)
        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = if (existing == null) "알람 추가" else "알람 고치기"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }

        timeText = findViewById(R.id.editTime)
        repeatText = findViewById(R.id.editRepeatText)
        label = findViewById(R.id.editLabel)
        soundRow = findViewById(R.id.editSound)

        if (existing != null) {
            time = existing.time
            days += existing.days
            sound = existing.sound
            label.setText(existing.label)
            findViewById<View>(R.id.editDelete).apply {
                visibility = View.VISIBLE
                setOnClickListener { confirmDelete(existing) }
            }
        }

        // 날짜 지정 모드: 요일 반복 대신 고른 날짜에 한 번만 울린다
        fixedDate = existing?.date
            ?: intent.getStringExtra(DailyAlarms.EXTRA_DATE)
                ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (fixedDate != null) {
            findViewById<TextView>(R.id.editRepeatTitle).text = "날짜"
            findViewById<TextView>(R.id.editRepeatHint).text = "고른 날짜에 한 번만 울리고 저절로 꺼져요"
            findViewById<View>(R.id.editDays).visibility = View.GONE
            findViewById<View>(R.id.editDayShortcuts).visibility = View.GONE
        }

        // 요일 버튼 7개
        val row = findViewById<LinearLayout>(R.id.editDays)
        for (d in order) {
            val b = AppCompatButton(this, null, 0).apply {
                text = d.ko()
                gravity = android.view.Gravity.CENTER
                textSize = 16f
                isAllCaps = false
                stateListAnimator = null
                minWidth = 0
                minHeight = 0
                setPadding(0, 0, 0, 0)
                typeface = androidx.core.content.res.ResourcesCompat.getFont(this@DailyEditActivity, R.font.jua)
                setOnClickListener {
                    if (d in days) days -= d else days += d
                    renderDays()
                }
            }
            row.addView(b, LinearLayout.LayoutParams(0, dp(44), 1f))
            dayButtons[d] = b
        }
        findViewById<View>(R.id.editEveryday).setOnClickListener { setDays(DayOfWeek.values().toSet()) }
        findViewById<View>(R.id.editWeekdays).setOnClickListener { setDays(DailyAlarm.WEEKDAYS) }
        findViewById<View>(R.id.editWeekend).setOnClickListener { setDays(DailyAlarm.WEEKEND) }
        findViewById<View>(R.id.editOnce).setOnClickListener { setDays(emptySet()) }

        findViewById<View>(R.id.editTimeChange).setOnClickListener { pickTime() }
        timeText.setOnClickListener { pickTime() }

        soundRow.findViewById<View>(R.id.soundTile).backgroundTintList =
            ColorStateList.valueOf(color(R.color.tint))
        soundRow.findViewById<ImageView>(R.id.soundIcon).apply {
            setImageResource(R.drawable.ic_bell)
            imageTintList = ColorStateList.valueOf(color(R.color.brown))
        }
        soundRow.findViewById<TextView>(R.id.soundLabel).text = "알람음"
        soundRow.findViewById<View>(R.id.soundSystem).setOnClickListener { pickSystemSound() }
        soundRow.findViewById<View>(R.id.soundFile).setOnClickListener {
            runCatching { fileLauncher.launch(arrayOf("audio/*")) }
                .onFailure { Toast.makeText(this, "파일을 고를 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show() }
        }

        findViewById<View>(R.id.editSave).setOnClickListener { save() }

        renderTime()
        renderDays()
        renderSound()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun setDays(set: Set<DayOfWeek>) {
        days.clear()
        days += set
        renderDays()
    }

    private fun pickTime() {
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(time.hour)
            .setMinute(time.minute)
            .setTitleText("알람 시간")
            .build()
        picker.addOnPositiveButtonClickListener {
            time = LocalTime.of(picker.hour, picker.minute)
            renderTime()
            renderDays()
        }
        picker.show(supportFragmentManager, "daily_time")
    }

    private fun renderTime() {
        timeText.text = time.hm()
    }

    private fun renderDays() {
        val fd = fixedDate
        if (fd != null) {
            repeatText.text = "${fd.md()} (${fd.dowKo()}) ${time.hm()}에 한 번 울려요"
            return
        }
        for ((d, b) in dayButtons) {
            val on = d in days
            b.setBackgroundResource(if (on) R.drawable.btn_primary else R.drawable.btn_outline)
            b.setTextColor(
                when {
                    on -> color(android.R.color.white)
                    d == DayOfWeek.SUNDAY -> color(R.color.bad_fg)
                    else -> color(R.color.brown_dark)
                },
            )
            b.setPadding(0, 0, 0, if (on) dp(4) else 0)
        }
        val preview = DailyAlarm(0, time, days.toSet())
        repeatText.text = if (preview.repeating) "${preview.repeatText()} ${time.hm()}에 울려요"
        else "${preview.repeatText()} ${time.hm()}에 한 번 울려요"
    }

    private fun pickSystemSound() {
        val current = sound.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "알람음")
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        runCatching { ringtoneLauncher.launch(intent) }
            .onFailure { Toast.makeText(this, "알람음 목록을 열 수 없어요", Toast.LENGTH_SHORT).show() }
    }

    private fun renderSound() {
        soundRow.findViewById<TextView>(R.id.soundName).text = soundName()
    }

    private fun soundName(): String {
        if (sound.isBlank()) return "휴대폰 기본 알람음"
        val uri = Uri.parse(sound)
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotBlank()) return it }
            }
        }
        runCatching { RingtoneManager.getRingtone(this, uri)?.getTitle(this) }.getOrNull()
            ?.let { if (it.isNotBlank()) return it }
        return "고른 소리 (찾을 수 없으면 기본 알람음)"
    }

    private fun save() {
        val fd = fixedDate
        if (fd != null && !fd.atTime(time).isAfter(java.time.LocalDateTime.now())) {
            Toast.makeText(this, "이미 지난 시간이에요. 시간을 다시 골라 주세요", Toast.LENGTH_SHORT).show()
            return
        }
        val alarm = DailyAlarm(
            id = if (id > 0) id else DailyAlarms.newId(this),
            time = time,
            days = if (fd != null) emptySet() else days.toSet(),
            label = label.text.toString().trim(),
            sound = sound,
            enabled = true,
            date = fd,
        )
        DailyAlarms.save(this, alarm)
        Toast.makeText(this, "${alarm.repeatText()} ${time.hm()}에 울려요", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun confirmDelete(alarm: DailyAlarm) {
        MaterialAlertDialogBuilder(this)
            .setTitle("이 알람을 삭제할까요?")
            .setMessage("${alarm.time.hm()} ${alarm.repeatText()} 알람을 지워요.")
            .setPositiveButton("삭제") { _, _ ->
                DailyAlarms.delete(this, alarm.id)
                finish()
            }
            .setNegativeButton("취소", null)
            .show()
    }
}
