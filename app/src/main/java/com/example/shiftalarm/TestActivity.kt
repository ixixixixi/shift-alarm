package com.example.shiftalarm

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 테스트 알람 화면: 5초/10초/30초 뒤에 울려 보고, 예약·울림·성공 상태를 보여 준다 */
class TestActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            renderTest()
            handler.postDelayed(this, 500L)
        }
    }

    private lateinit var testIcon: ImageView
    private lateinit var testState: TextView
    private lateinit var testBig: TextView
    private lateinit var testSub: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_test)

        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "테스트 알람"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }

        testIcon = findViewById(R.id.testIcon)
        testState = findViewById(R.id.testState)
        testBig = findViewById(R.id.testBig)
        testSub = findViewById(R.id.testSub)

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
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)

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
