package com.example.shiftalarm

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate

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

    /** 백그라운드에서 동기화한 뒤 결과를 그린다. 오류가 나면 내용을 화면에 보여 준다. */
    private fun syncAndRefresh() {
        statusText.text = "동기화 중..."
        val app = applicationContext
        Thread {
            try {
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
            appendLine("DAY → 05:30 / NIGHT → 17:30 / OFF → 알람 없음")
            appendLine("알람은 1분 뒤 자동으로 꺼집니다.")
            appendLine()
            append("갤럭시 설정 → 앱 → 교대 알람 → 배터리 → '제한 없음'으로 바꿔 주세요.")
        }
    }
}
