package com.example.shiftalarm

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.provider.AlarmClock
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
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
    private lateinit var draftWake: LocalTime
    private lateinit var wakeCard: View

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
        wakeCard = findViewById(R.id.wakeCard)
        setupCard(wakeCard, ShiftType.NIGHT, "야간 후 기상")
        draftWake = AlarmSettings.wakeTime(this)
        wakeCard.findViewById<View>(R.id.timeChange).setOnClickListener { pickWake() }

        draftDay = AlarmSettings.dayTime(this)
        draftNight = AlarmSettings.nightTime(this)
        renderTimes()

        setupSwitches()
        setupSounds()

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

    private var previewPlayer: MediaPlayer? = null
    private var previewTarget: ShiftType? = null
    private val previewHandler = Handler(Looper.getMainLooper())
    private val stopPreviewTask = Runnable { stopPreview() }

    private fun stopPreview() {
        previewHandler.removeCallbacks(stopPreviewTask)
        previewPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        previewPlayer = null
        previewTarget = null
        if (::dayCard.isInitialized) renderPreviewButtons()
    }

    private fun renderPreviewButtons() {
        for ((rowId, type) in SOUND_ROWS) {
            findViewById<View>(rowId).findViewById<TextView>(R.id.soundPreview).text =
                if (previewTarget == type) "■ 미리듣기 중지" else "▶ 미리듣기"
        }
    }

    private fun togglePreview(type: ShiftType) {
        if (previewTarget == type) { stopPreview(); return }
        stopPreview()
        val raw = AlarmSettings.soundOf(this, type)
        val chosen = raw.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        var usedFallback = false
        for (uri in listOfNotNull(chosen, fallback).distinct()) {
            val candidate = MediaPlayer()
            val ok = runCatching {
                candidate.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                candidate.setDataSource(this, uri)
                candidate.isLooping = false
                candidate.prepare()
                candidate.setOnCompletionListener { stopPreview() }
                candidate.start()
            }.isSuccess
            if (ok) {
                previewPlayer = candidate
                previewTarget = type
                if (usedFallback) Toast.makeText(this, "선택한 파일을 열 수 없어 기본 알람음을 재생해요", Toast.LENGTH_LONG).show()
                renderPreviewButtons()
                previewHandler.postDelayed(stopPreviewTask, 10_000L)
                return
            }
            runCatching { candidate.release() }
            usedFallback = true
        }
        Toast.makeText(this, "알람음을 재생할 수 없어요. 파일과 기본 알람음을 확인해 주세요", Toast.LENGTH_LONG).show()
    }

    override fun onStop() {
        stopPreview()
        super.onStop()
    }

    // ---------- 알람음 ----------

    /** 지금 고르고 있는 알람음 칸 (DAY / NIGHT / OFF = WAKE UP) */
    private var soundTarget = ShiftType.DAY

    // 휴대폰 기본 알람음 목록 (미리 들어 보고 고르는 시스템 화면)
    private val ringtoneLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            // "기본값"을 고르면 null → 빈 값(휴대폰 기본 알람음)으로 저장
            AlarmSettings.setSound(this, soundTarget, uri?.toString().orEmpty())
            renderSounds()
            Toast.makeText(this, "알람음을 바꿨어요", Toast.LENGTH_SHORT).show()
        }

    // 휴대폰에 저장된 음악 파일
    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            // 앱을 다시 켜도 이 파일을 읽을 수 있게 권한을 계속 유지
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            AlarmSettings.setSound(this, soundTarget, uri.toString())
            renderSounds()
            Toast.makeText(this, "알람음을 바꿨어요", Toast.LENGTH_SHORT).show()
        }

    private fun setupSounds() {
        for ((rowId, type) in SOUND_ROWS) {
            val row = findViewById<View>(rowId)
            val wake = type == ShiftType.OFF
            row.findViewById<View>(R.id.soundTile).backgroundTintList =
                ColorStateList.valueOf(color(if (wake) R.color.night_tint else ShiftLook.tint(type)))
            row.findViewById<ImageView>(R.id.soundIcon).apply {
                setImageResource(if (wake) R.drawable.ic_alarm else ShiftLook.icon(type))
                imageTintList = ColorStateList.valueOf(color(if (wake) R.color.night_fg else ShiftLook.fg(type)))
            }
            row.findViewById<TextView>(R.id.soundLabel).text = soundLabel(type)
            val musicButton = row.findViewById<TextView>(R.id.soundMusicService)
            if (type == ShiftType.OFF) {
                musicButton.visibility = View.GONE
            } else {
                musicButton.visibility = View.VISIBLE
                musicButton.text = if (type == ShiftType.DAY)
                    "YouTube Music · Google 시계에서 설정"
                else "Spotify · Google 시계에서 설정"
                musicButton.setOnClickListener { openGoogleClock(type) }
                musicButton.setOnLongClickListener { testGoogleClockAlarm(type); true }
            }
            row.findViewById<View>(R.id.soundPreview).setOnClickListener { togglePreview(type) }
            row.findViewById<View>(R.id.soundSystem).setOnClickListener { pickSystemSound(type) }
            row.findViewById<View>(R.id.soundFile).setOnClickListener {
                stopPreview()
                soundTarget = type
                runCatching { fileLauncher.launch(arrayOf("audio/*")) }
                    .onFailure { Toast.makeText(this, "파일을 고를 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show() }
            }
        }
        renderSounds()
    }

    /** Google 시계는 스트리밍 음악 알람을 자체 관리한다. shift-alarm 예약은 변경하지 않는다. */
    private fun openGoogleClock(type: ShiftType) {
        stopPreview()
        val service = if (type == ShiftType.DAY) "YouTube Music" else "Spotify"
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("$service · Google 시계")
            .setMessage("Google 시계에서 $service 음악을 선택할 수 있어요. 다만 이 설정은 shift-alarm의 알람음에 자동 적용되지 않으며, Google 시계에서 별도 알람을 만들면 두 알람이 동시에 울릴 수 있습니다. 버튼을 길게 누르면 알람 생성 실험을 할 수 있습니다.")
            .setNegativeButton("취소", null)
            .setPositiveButton("Google 시계 열기") { _, _ ->
                val launch = packageManager.getLaunchIntentForPackage("com.google.android.deskclock")
                    ?: Intent(AlarmClock.ACTION_SHOW_ALARMS).setPackage("com.google.android.deskclock")
                runCatching { startActivity(launch) }.onFailure {
                    Toast.makeText(this, "Google 시계를 열 수 없어요. Google 시계 앱이 활성화되어 있는지 확인해 주세요.", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    /** 실험 전용: 버튼을 길게 누르면 Google 시계에 알람 설정 화면을 요청한다. */
    private fun testGoogleClockAlarm(type: ShiftType) {
        val time = if (type == ShiftType.DAY) AlarmSettings.dayTime(this) else AlarmSettings.nightTime(this)
        val label = if (type == ShiftType.DAY) "DAY YouTube Music 테스트" else "NIGHT Spotify 테스트"
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Google 시계 알람 생성 실험")
            .setMessage("$label · ${time.hm()}\n\n이 버튼은 Google 시계에 별도 알람 생성을 요청합니다. 스트리밍 음악은 Google 시계에서 직접 선택해야 하며, shift-alarm 알람과 동시에 울릴 수 있습니다. 테스트 후 Google 시계에서 생성된 알람을 직접 삭제하세요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("실험 알람 만들기") { _, _ ->
                val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                    .setPackage("com.google.android.deskclock")
                    .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                runCatching { startActivity(intent) }.onFailure {
                    // Some installed Clock apps expose a launcher but not a package-targeted SET_ALARM handler.
                    // Let the user explicitly select a compatible clock; never silently target Samsung Clock.
                    val generic = Intent(intent).setPackage(null)
                    runCatching {
                        startActivity(Intent.createChooser(generic, "알람을 만들 시계 앱 선택"))
                    }.onFailure {
                        Toast.makeText(
                            this,
                            "알람 생성 요청을 처리할 시계 앱이 없어요. Google 시계에서 직접 알람을 만들어 주세요.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            .show()
    }

    private fun pickSystemSound(type: ShiftType) {
        stopPreview()
        soundTarget = type
        val current = AlarmSettings.soundOf(this, type).takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, soundLabel(type))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)   // 무음은 고를 수 없게
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        runCatching { ringtoneLauncher.launch(intent) }
            .onFailure { Toast.makeText(this, "알람음 목록을 열 수 없어요", Toast.LENGTH_SHORT).show() }
    }

    private val SOUND_ROWS = listOf(
        R.id.daySound to ShiftType.DAY,
        R.id.nightSound to ShiftType.NIGHT,
        R.id.wakeSound to ShiftType.OFF,
    )

    private fun soundLabel(type: ShiftType) = when (type) {
        ShiftType.DAY -> "DAY 알람음"
        ShiftType.NIGHT -> "NIGHT 알람음"
        ShiftType.OFF -> "WAKE UP 알람음 (야간 후 기상)"
    }

    private fun renderSounds() {
        for ((rowId, type) in SOUND_ROWS) {
            findViewById<View>(rowId).findViewById<TextView>(R.id.soundName).text = soundName(type)
        }
    }

    private fun soundName(type: ShiftType): String = AlarmSettings.soundName(this, type)

    // ---------- 알람 켜기 / 끄기 ----------

    private lateinit var allSwitch: MaterialSwitch
    private lateinit var daySwitch: MaterialSwitch
    private lateinit var nightSwitch: MaterialSwitch
    private lateinit var wakeSwitch: MaterialSwitch

    private fun setupSwitches() {
        allSwitch = findViewById(R.id.allSwitch)
        daySwitch = findViewById(R.id.daySwitch)
        nightSwitch = findViewById(R.id.nightSwitch)
        wakeSwitch = findViewById(R.id.wakeSwitch)
        val brown = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(color(R.color.brown), color(R.color.line)),
        )
        listOf(allSwitch, daySwitch, nightSwitch, wakeSwitch).forEach { it.trackTintList = brown }

        allSwitch.isChecked = AlarmSettings.allOn(this)
        daySwitch.isChecked = AlarmSettings.dayOn(this)
        nightSwitch.isChecked = AlarmSettings.nightOn(this)
        wakeSwitch.isChecked = AlarmSettings.wakeOn(this)
        renderSwitches()
        setupWakeSwitch()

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

    private fun setupWakeSwitch() {
        wakeSwitch.setOnCheckedChangeListener { _, on ->
            AlarmSettings.setWakeOn(this, on)
            WakeAlarm.clearOverrides(this)   // 스위치를 켜면 모든 날 켜짐, 끄면 모든 날 꺼짐. 그다음 목록에서 날짜별로 바꿀 수 있다
            applySwitch(if (on) "야간 후 기상 알람을 켰어요" else "야간 후 기상 알람을 껐어요. 예약된 기상 알람도 지웠어요")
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
        wakeSwitch.isEnabled = all
        findViewById<TextView>(R.id.allSub).text =
            if (all) "DAY · NIGHT 알람 모두" else "꺼져 있어요. 어떤 알람도 울리지 않아요"
        dayCard.alpha = if (AlarmSettings.isEnabled(this, ShiftType.DAY)) 1f else 0.45f
        nightCard.alpha = if (AlarmSettings.isEnabled(this, ShiftType.NIGHT)) 1f else 0.45f
        // 스위치를 꺼도 따로 켠 날은 이 시간으로 울리므로, 전체 알람이 꺼졌을 때만 흐리게
        val wakeAlpha = if (AlarmSettings.allOn(this)) 1f else 0.45f
        wakeCard.alpha = wakeAlpha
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

    private fun pickWake() {
        val current = draftWake
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(current.hour)
            .setMinute(current.minute)
            .setTitleText("야간 후 기상 시간")
            .build()
        picker.addOnPositiveButtonClickListener {
            val picked = LocalTime.of(picker.hour, picker.minute)
            draftWake = picked
            renderTimes()
        }
        picker.show(supportFragmentManager, "wake_picker")
    }

    private fun renderTimes() {
        dayCard.findViewById<TextView>(R.id.timeValue).text = draftDay.hm()
        nightCard.findViewById<TextView>(R.id.timeValue).text = draftNight.hm()
        wakeCard.findViewById<TextView>(R.id.timeValue).text = draftWake.hm()
        val wakeUnsaved = draftWake != AlarmSettings.wakeTime(this)
        val unsaved = wakeUnsaved || draftDay != AlarmSettings.dayTime(this) || draftNight != AlarmSettings.nightTime(this)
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
        AlarmSettings.saveWake(this, draftWake)
        renderTimes()
        Toast.makeText(this, "저장했어요. 알람을 새 시간으로 맞출게요", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread { runCatching { ShiftSync.sync(app) } }.start()
    }
}
