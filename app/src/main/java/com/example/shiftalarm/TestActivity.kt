package com.example.shiftalarm

import android.content.Intent
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import android.provider.AlarmClock
import android.widget.Toast
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 테스트 알람 화면: 2초/5초 뒤에 울려 보고, 예약·울림·성공 상태를 보여 준다 */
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
    private lateinit var dayPick: TextView
    private lateinit var nightPick: TextView
    private lateinit var wakePick: TextView
    private lateinit var soundNow: TextView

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

        dayPick = findViewById(R.id.testDayPick)
        nightPick = findViewById(R.id.testNightPick)
        wakePick = findViewById(R.id.testWakePick)
        wakePick.setOnClickListener { pickSound(ShiftType.OFF) }
        soundNow = findViewById(R.id.testSoundName)
        dayPick.setOnClickListener { pickSound(ShiftType.DAY) }
        nightPick.setOnClickListener { pickSound(ShiftType.NIGHT) }

        findViewById<View>(R.id.testYouTubeMusic).setOnClickListener { testStreaming("YouTube Music") }
        findViewById<View>(R.id.testSpotify).setOnClickListener { testStreaming("Spotify") }

        findViewById<View>(R.id.test2Button).setOnClickListener { startTest(2) }
        findViewById<View>(R.id.test5Button).setOnClickListener { startTest(5) }
        findViewById<View>(R.id.testCancelButton).setOnClickListener {
            TestAlarm.cancel(this)
            renderTest()
        }
    }

    override fun onResume() {
        super.onResume()
        renderPick()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun testStreaming(service: String) {
        val nextMinute = LocalDateTime.now().plusMinutes(1).withSecond(0).withNano(0)
        val target = nextMinute.format(DateTimeFormatter.ofPattern("HH:mm"))
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("$service 빠른 테스트")
            .setMessage("Google 시계에서 $target 알람을 직접 만들고 $service 음악을 선택하세요. 다음 분까지 남은 시간만 기다리면 됩니다(최대 약 1분). 설정에 시간이 걸려 해당 분을 넘겼다면 그 다음 분으로 지정하세요.\\n\\n이 테스트는 Google 시계의 별도 알람이며, 2초/5초 버튼은 로컬 알람음만 테스트합니다. 테스트 후 Google 시계의 알람을 삭제하세요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("Google 시계 열기") { _, _ ->
                val intent = packageManager.getLaunchIntentForPackage("com.google.android.deskclock")
                    ?: Intent(AlarmClock.ACTION_SHOW_ALARMS).setPackage("com.google.android.deskclock")
                runCatching { startActivity(intent) }.onFailure {
                    Toast.makeText(this, "Google 시계를 열 수 없어요", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)

    // ---------- 테스트 알람 ----------

    private fun pickSound(type: ShiftType) {
        TestAlarm.setSoundType(this, type)
        renderPick()
    }

    /** 고른 쪽은 진한 갈색 입체 버튼, 아닌 쪽은 테두리 버튼 */
    private fun renderPick() {
        val type = TestAlarm.soundType(this)
        for ((btn, t) in listOf(dayPick to ShiftType.DAY, nightPick to ShiftType.NIGHT, wakePick to ShiftType.OFF)) {
            val on = t == type
            btn.setBackgroundResource(if (on) R.drawable.btn_primary else R.drawable.btn_outline)
            btn.setTextColor(if (on) color(android.R.color.white) else color(R.color.brown_dark))
            btn.setPadding(0, 0, 0, if (on) dp(5) else 0)
        }
        soundNow.text = "울릴 소리: ${AlarmSettings.soundName(this, type)}"
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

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
