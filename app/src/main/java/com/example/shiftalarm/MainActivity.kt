package com.example.shiftalarm

import android.Manifest
import android.app.TimePickerDialog
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate
import java.time.LocalTime

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            syncAndRefresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)

        findViewById<Button>(R.id.permButton).setOnClickListener { requestPermissions() }
        findViewById<Button>(R.id.syncButton).setOnClickListener { syncAndRefresh() }
        findViewById<Button>(R.id.timeDayButton).setOnClickListener { pickTime(ShiftType.DAY) }
        findViewById<Button>(R.id.timeNightButton).setOnClickListener { pickTime(ShiftType.NIGHT) }

        ShiftSyncWorker.enqueuePeriodic(this)
    }

    override fun onResume() {
        super.onResume()
        syncAndRefresh()
    }

    private fun requestPermissions() {
        val permissions = mutableListOf(Manifest.permission.READ_CALENDAR)
        if (Build.VERSION.SDK_INT >= 33) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    /** 시간 선택창을 띄우고, 고르면 기존 알람을 전부 새 시간으로 다시 맞춘다. */
    private fun pickTime(type: ShiftType) {
        val current = AlarmSettings.timeOf(this, type) ?: return
        TimePickerDialog(
            this,
            { _, hour, minute ->
                AlarmSettings.save(this, type, LocalTime.of(hour, minute))
                syncAndRefresh(resetAll = true)
            },
            current.hour,
            current.minute,
            true,
        ).show()
    }

    /** 백그라운드에서 동기화한 뒤 결과를 그린다. resetAll이면 기존 알람을 모두 취소하고 다시 맞춘다. */
    private fun syncAndRefresh(resetAll: Boolean = false) {
        statusText.text = "동기화 중..."
        val app = applicationContext
        Thread {
            try {
                if (resetAll) {
                    AlarmStore.all(app).forEach { (date, type) ->
                        AlarmScheduler.cancel(app, date, type)
                    }
                }
                ShiftSync.sync(app)
                val today = LocalDate.now()
                val found = ShiftCalendar.readTypes(app, today, today.plusDays(30))
                val alarms = AlarmStore.all(app).size
                val hasPermission = ShiftCalendar.hasPermission(app)
                runOnUiThread {
                    showStatus(hasPermission, found.values.toList(), alarms)
                }
            } catch (e: Throwable) {
                val detail = e.stackTraceToString().take(1500)
                runOnUiThread {
                    statusText.text = "오류가 났습니다:\n$detail"
                }
            }
        }.start()
    }

    private fun showStatus(hasPermission: Boolean, types: List<ShiftType>, alarms: Int) {
        fun countOf(type: ShiftType) = types.count { it == type }
        fun timeText(type: ShiftType): String {
            val t = AlarmSettings.timeOf(this, type) ?: return ""
            return String.format("%02d:%02d", t.hour, t.minute)
        }
        val dayTime = timeText(ShiftType.DAY)
        val nightTime = timeText(ShiftType.NIGHT)

        statusText.text = buildString {
            appendLine(
                if (hasPermission) "캘린더 권한: 허용됨"
                else "캘린더 권한: 필요 (권한 허용 버튼을 누르세요)"
            )
            appendLine(
                "앞으로 30일 안에서 읽은 일정: " +
                    "DAY ${countOf(ShiftType.DAY)}일 / " +
                    "NIGHT ${countOf(ShiftType.NIGHT)}일 / " +
                    "OFF ${countOf(ShiftType.OFF)}일"
            )
            appendLine("예약된 알람: ${alarms}개")
            appendLine()
            appendLine("DAY → $dayTime / NIGHT → $nightTime / OFF → 알람 없음")
            appendLine("알람은 1분 뒤 자동으로 꺼집니다.")
            appendLine()
            append("갤럭시 설정 → 앱 → 교대 알람 → 배터리 → '제한 없음'으로 바꿔 주세요.")
        }
    }
}
