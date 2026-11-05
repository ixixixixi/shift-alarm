package com.example.shiftalarm

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 알람이 울릴 때 뜨는 전체화면. "알람 끄기"를 누르면 소리·진동을 멈추고 닫힌다. */
class AlarmActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var countdownText: TextView
    private lateinit var snoozeButton: View

    private val tick = object : Runnable {
        override fun run() {
            // 30초 자동 종료나 알림의 "끄기"로 멈췄으면 화면도 닫는다
            if (!RingService.isRinging) {
                finish()
                return
            }
            val left = maxOf(0L, (RingService.endsAt - System.currentTimeMillis() + 999) / 1000)
            val n = RingService.currentSnooze
            countdownText.text = if (n > 0) "다시 울림 ${n}번째 · ${left}초 뒤 멈춤" else "자동 종료까지 ${left}초"
            snoozeButton.visibility = if (RingService.currentIsTest) View.GONE else View.VISIBLE
            handler.postDelayed(this, 500L)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 잠금화면 위에 띄우고 화면을 켠다
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_alarm)
        countdownText = findViewById(R.id.countdownText)
        snoozeButton = findViewById(R.id.snoozeButton)
        snoozeButton.setOnClickListener {
            RingService.snooze(this)
            finish()
        }
        showContent(intent)

        findViewById<View>(R.id.stopButton).setOnClickListener {
            RingService.stop(this)
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showContent(intent)
    }

    private fun showContent(intent: Intent) {
        findViewById<TextView>(R.id.labelText).text =
            intent.getStringExtra(RingService.EXTRA_LABEL) ?: "알람"
        val time = intent.getStringExtra(RingService.EXTRA_TIME).orEmpty()
        findViewById<TextView>(R.id.timeText).apply {
            text = time
            visibility = if (time.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    companion object {
        fun intent(context: Context, label: String, timeText: String): Intent =
            Intent(context, AlarmActivity::class.java)
                .putExtra(RingService.EXTRA_LABEL, label)
                .putExtra(RingService.EXTRA_TIME, timeText)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
