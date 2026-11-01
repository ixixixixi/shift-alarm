package com.example.shiftalarm

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            ShiftSyncWorker.runNow(this)
            refresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        statusText = findViewById(R.id.statusText)

        findViewById<Button>(R.id.permButton).setOnClickListener { requestPermissions() }
        findViewById<Button>(R.id.syncButton).setOnClickListener {
            ShiftSyncWorker.runNow(this)
            refresh()
        }

        ShiftSyncWorker.enqueuePeriodic(this)
    }

    override fun onResume() {
        super.onResume()
        ShiftSyncWorker.runNow(this)
        refresh()
    }

    private fun requestPermissions() {
        val permissions = mutableListOf(Manifest.permission.READ_CALENDAR)
        if (Build.VERSION.SDK_INT >= 33) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun refresh() {
        val calendarOk = ShiftCalendar.hasPermission(this)
        val count = AlarmStore.all(this).size
        statusText.text = buildString {
            appendLine(
                if (calendarOk) "캘린더 권한: 허용됨"
                else "캘린더 권한: 필요 (권한 허용 버튼을 누르세요)"
            )
            appendLine("예약된 알람: ${count}개")
            appendLine()
            appendLine("DAY → 05:30 / NIGHT → 17:30 / OFF → 알람 없음")
            appendLine("알람은 1분 뒤 자동으로 꺼집니다.")
            appendLine()
            append("갤럭시 설정 → 앱 → 교대 알람 → 배터리 → '제한 없음'으로 바꿔 주세요.")
        }
    }
}
