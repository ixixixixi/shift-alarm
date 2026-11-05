package com.example.shiftalarm

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import java.time.LocalDate
import java.time.LocalTime

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())

    /** 권한 상태와 테스트 알람 상태를 1초마다 새로 그린다 */
    private val ticker = object : Runnable {
        override fun run() {
            refreshLive()
            handler.postDelayed(this, 1000L)
        }
    }

    private lateinit var permText: TextView
    private lateinit var nextText: TextView
    private lateinit var registerText: TextView
    private lateinit var alarmList: RecyclerView
    private lateinit var dayDraftText: TextView
    private lateinit var nightDraftText: TextView
    private lateinit var testText: TextView
    private lateinit var logText: TextView
    private val listAdapter = AlarmListAdapter()

    // 시간 선택창에서 고른 값. "저장"을 눌러야 실제로 저장된다.
    private var draftDay: LocalTime = LocalTime.of(5, 30)
    private var draftNight: LocalTime = LocalTime.of(17, 30)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            syncAndRefresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 지난번에 오류로 꺼졌으면 메인 화면을 그리기 전에 오류 화면부터 보여 준다
        if (CrashLog.last(this) != null) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_main)

        permText = findViewById(R.id.permText)
        nextText = findViewById(R.id.nextText)
        registerText = findViewById(R.id.registerText)
        alarmList = findViewById(R.id.alarmList)
        dayDraftText = findViewById(R.id.dayDraftText)
        nightDraftText = findViewById(R.id.nightDraftText)
        testText = findViewById(R.id.testText)
        logText = findViewById(R.id.logText)

        alarmList.layoutManager = LinearLayoutManager(this)
        alarmList.adapter = listAdapter

        draftDay = AlarmSettings.dayTime(this)
        draftNight = AlarmSettings.nightTime(this)
        updateDraftLabels()

        findViewById<Button>(R.id.permButton).setOnClickListener { requestPermissions() }
        findViewById<Button>(R.id.alarmScreenButton).setOnClickListener { openAlarmScreenSettings() }
        findViewById<Button>(R.id.dayPickButton).setOnClickListener { pickTime(isDay = true) }
        findViewById<Button>(R.id.nightPickButton).setOnClickListener { pickTime(isDay = false) }
        findViewById<Button>(R.id.saveTimeButton).setOnClickListener { saveTimes() }
        findViewById<Button>(R.id.test5Button).setOnClickListener { startTest(5) }
        findViewById<Button>(R.id.test10Button).setOnClickListener { startTest(10) }
        findViewById<Button>(R.id.test30Button).setOnClickListener { startTest(30) }
        findViewById<Button>(R.id.testCancelButton).setOnClickListener { cancelTest() }
        findViewById<Button>(R.id.syncButton).setOnClickListener { syncAndRefresh() }

        ShiftSyncWorker.enqueuePeriodic(this)
    }

    override fun onResume() {
        super.onResume()
        syncAndRefresh()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun requestPermissions() {
        val permissions = mutableListOf(Manifest.permission.READ_CALENDAR)
        if (Build.VERSION.SDK_INT >= 33) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    // ---------- 1. 알람 시간 설정 ----------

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
            updateDraftLabels()
        }
        picker.show(supportFragmentManager, if (isDay) "day_picker" else "night_picker")
    }

    private fun updateDraftLabels() {
        dayDraftText.text = "DAY 알람: ${draftDay.hm()}"
        nightDraftText.text = "NIGHT 알람: ${draftNight.hm()}"
    }

    /** 저장 후 바로 재동기화. 이미 등록된 알람은 그대로 두고, 새로 등록되는 날부터 새 시간을 쓴다. */
    private fun saveTimes() {
        AlarmSettings.save(this, draftDay, draftNight)
        Toast.makeText(this, "알람 시간을 저장했습니다", Toast.LENGTH_SHORT).show()
        syncAndRefresh()
    }

    // ---------- 8. 테스트 알람 ----------

    private fun startTest(seconds: Int) {
        TestAlarm.schedule(this, seconds)
        refreshLive()
    }

    private fun cancelTest() {
        TestAlarm.cancel(this)
        refreshLive()
    }

    // ---------- 동기화와 화면 그리기 ----------

    private class Snapshot(
        val rows: List<AlarmRow>,
        val next: StoredAlarm?,
        val storedCount: Int,
        val registeredCount: Int,
        val logs: List<String>,
    )

    /** 백그라운드에서 동기화한 뒤 결과를 그린다. 오류가 나면 내용을 로그 칸에 보여 준다. */
    private fun syncAndRefresh() {
        logText.text = "동기화 중..."
        val app = applicationContext
        Thread {
            try {
                ShiftSync.sync(app)
                val snapshot = loadSnapshot(app)
                runOnUiThread { render(snapshot) }
            } catch (e: Throwable) {
                val detail = e.stackTraceToString().take(1500)
                runOnUiThread { logText.text = "오류가 났습니다:\n$detail" }
            }
        }.start()
    }

    private fun loadSnapshot(app: Context): Snapshot {
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        val wanted = ShiftCalendar.readShifts(app, today, today.plusDays(ShiftSync.DAYS_AHEAD))
        val stored = AlarmStore.all(app)

        val rows = wanted.toSortedMap().map { (date, shift) ->
            if (shift.type == ShiftType.OFF) {
                AlarmRow(date, shift.type, shift.title, null, registered = false, passed = false)
            } else {
                // 이미 등록된 알람은 등록 당시 시각을, 아니면 현재 설정 시각을 보여 준다
                val time = stored[date]?.takeIf { it.type == shift.type }?.time
                    ?: AlarmSettings.timeOf(app, shift.type)
                val registered = AlarmScheduler.isRegistered(app, date, shift.type)
                val passed = time != null && AlarmScheduler.triggerMillis(date, time) <= now
                AlarmRow(date, shift.type, shift.title, time?.hm(), registered, passed)
            }
        }

        val next = stored.values
            .filter { it.triggerMillis > now }
            .minByOrNull { it.triggerMillis }
        val registeredCount = stored.values.count {
            AlarmScheduler.isRegistered(app, it.date, it.type)
        }
        return Snapshot(rows, next, stored.size, registeredCount, SyncLog.recent(app))
    }

    private fun render(s: Snapshot) {
        // 3. 다음 알람
        nextText.text = s.next?.let { "${it.date.md()} ${it.title}\n${it.time.hm()}" }
            ?: "예약된 다음 알람이 없습니다"

        // 4. 시스템 등록 상태
        registerText.text = when {
            s.storedCount == 0 -> "❌ 등록 안됨 (예약된 알람 없음)"
            s.registeredCount == s.storedCount -> "✅ 시스템 등록 완료 (${s.storedCount}개)"
            s.registeredCount == 0 -> "❌ 등록 안됨"
            else -> "⚠ 일부만 등록됨 (${s.registeredCount}/${s.storedCount})"
        }

        // 3. 예약 알람 목록
        listAdapter.submit(s.rows)

        // 6. 최근 동기화 로그
        logText.text = if (s.logs.isEmpty()) "아직 기록이 없습니다" else s.logs.joinToString("\n")

        refreshLive()
    }

    private fun refreshLive() {
        permText.text = permissionStatus()
        testText.text = testStatus()
    }

    // 5. 권한 상태
    private fun permissionStatus(): String {
        val calendar = if (ShiftCalendar.hasPermission(this)) "✅ 캘린더 권한"
        else "❌ 캘린더 권한 없음"
        val notification = if (NotificationManagerCompat.from(this).areNotificationsEnabled()) "✅ 알림 권한"
        else "❌ 알림 권한 없음"
        val battery = if (getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)) {
            "✅ 배터리 최적화 제외됨"
        } else {
            "⚠ 배터리 최적화 제외 필요"
        }
        val overlay = if (Settings.canDrawOverlays(this)) "✅ 다른 앱 위에 표시 (큰 알람 화면)"
        else "⚠ 다른 앱 위에 표시 필요 (큰 알람 화면)"
        val lines = mutableListOf(calendar, notification, battery, overlay)
        if (Build.VERSION.SDK_INT >= 34) {
            lines += if (getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
                "✅ 전체 화면 알림"
            } else {
                "⚠ 전체 화면 알림 허용 필요"
            }
        }
        return lines.joinToString("\n")
    }

    /** 큰 알람 화면에 필요한 설정 중 아직 안 된 것 하나를 연다. */
    private fun openAlarmScreenSettings() {
        val pkg = Uri.parse("package:$packageName")
        val intent = when {
            !Settings.canDrawOverlays(this) ->
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            Build.VERSION.SDK_INT >= 34 &&
                !getSystemService(NotificationManager::class.java).canUseFullScreenIntent() ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
            !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) ->
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            else -> {
                Toast.makeText(this, "필요한 설정이 모두 되어 있습니다", Toast.LENGTH_SHORT).show()
                return
            }
        }
        runCatching { startActivity(intent) }.onFailure {
            // 기기에서 해당 화면을 못 열면 앱 정보 화면으로
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
    }

    // 9. 테스트 예약 상태
    private fun testStatus(): String {
        val s = TestAlarm.state(this)
        val now = System.currentTimeMillis()
        val body = when (s.status) {
            TestState.Status.IDLE -> "아직 테스트하지 않았습니다"
            TestState.Status.SCHEDULED -> {
                val left = maxOf(0L, (s.triggerAt - now + 999) / 1000)
                if (left > 0) {
                    "✅ 예약됨\n${s.label}\n${s.triggerAt.clock("HH:mm:ss")} 실행 예정\n남은 시간 ${left}초"
                } else {
                    "⏳ 곧 실행됩니다\n${s.label}"
                }
            }
            TestState.Status.RINGING -> {
                val left = maxOf(0L, (s.ringStartedAt + s.ringMs - now + 999) / 1000)
                "🔔 테스트 실행 중\n${s.label}\n자동 종료까지 ${left}초"
            }
            TestState.Status.SUCCESS -> "✅ 마지막 테스트 성공\n${s.lastSuccessAt.clock("HH:mm:ss")}"
            TestState.Status.CANCELLED -> "⛔ 테스트 취소됨"
        }
        return body
    }
}
