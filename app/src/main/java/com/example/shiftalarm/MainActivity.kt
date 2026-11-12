package com.example.shiftalarm

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.time.LocalDate
import java.time.temporal.ChronoUnit

class MainActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())

    /** 권한 상태와 남은 시간을 1초마다 새로 그린다 */
    private val ticker = object : Runnable {
        override fun run() {
            refreshLive()
            handler.postDelayed(this, 1000L)
        }
    }

    private lateinit var greetText: TextView
    private lateinit var regChip: View
    private lateinit var regIcon: ImageView
    private lateinit var regText: TextView
    private lateinit var nextDateText: TextView
    private lateinit var nextTimeText: TextView
    private lateinit var nextSubText: TextView
    private lateinit var fixButton: View
    private lateinit var skipButton: TextView
    private lateinit var emptyText: TextView
    private lateinit var alarmList: RecyclerView
    private val listAdapter = AlarmListAdapter(
        onToggle = { row -> confirmToggle(row) },
        onWakeToggle = { row -> confirmWakeToggle(row) },
    )

    /** 다음 근무 알람 (건너뛴 날 포함) */
    private var next: NextAlarm? = null

    /** 맨 위 "다음 알람" 카드: 근무 알람이나 기상 알람 중 가장 빠른 것 */
    private data class NextAlarm(
        val row: AlarmRow,
        val wake: Boolean,
        val title: String,
        val timeText: String,
        val skipped: Boolean,
        val triggerMillis: Long,
    )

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

        greetText = findViewById(R.id.greetText)
        regChip = findViewById(R.id.regChip)
        regIcon = findViewById(R.id.regIcon)
        regText = findViewById(R.id.regText)
        nextDateText = findViewById(R.id.nextDateText)
        nextTimeText = findViewById(R.id.nextTimeText)
        nextSubText = findViewById(R.id.nextSubText)
        // 남은 시간을 누르면 초 단위 표시를 켜고 끈다 (앱을 다시 열어도 유지)
        nextSubText.setOnClickListener {
            val on = !showSeconds()
            getSharedPreferences(UI_PREFS, MODE_PRIVATE).edit().putBoolean(KEY_SECONDS, on).apply()
            refreshLive()
        }
        fixButton = findViewById(R.id.fixButton)
        skipButton = findViewById(R.id.skipButton)
        emptyText = findViewById(R.id.emptyText)
        alarmList = findViewById(R.id.alarmList)

        alarmList.layoutManager = LinearLayoutManager(this)
        alarmList.adapter = listAdapter
        // 목록은 정해진 높이 안에서 따로 스크롤된다 (약 5줄). 화면 전체가 길게 늘어나지 않게.
        alarmList.isNestedScrollingEnabled = true

        findViewById<View>(R.id.syncButton).setOnClickListener {
            Toast.makeText(this, "동기화할게요", Toast.LENGTH_SHORT).show()
            syncAndRefresh()
        }
        fixButton.setOnClickListener {
            if (!Perms.calendar(this) || !Perms.notifications(this)) requestPermissions()
            else Perms.openNextSetting(this)
        }
        skipButton.setOnClickListener {
            next?.let { n -> if (n.wake) toggleWakeSkip(n.row) else toggleSkip(n.row) }
        }
        findViewById<View>(R.id.menuSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.menuDaily).setOnClickListener {
            startActivity(Intent(this, DailyActivity::class.java))
        }
        findViewById<View>(R.id.menuTest).setOnClickListener {
            startActivity(Intent(this, TestActivity::class.java))
        }

        ShiftSyncWorker.enqueuePeriodic(this)
        ShiftSyncWorker.watchCalendar(this)
    }

    override fun onResume() {
        super.onResume()
        renderDailyMenu()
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

    private fun color(id: Int) = ContextCompat.getColor(this, id)

    /** 메뉴의 "일상 알람" 설명: 켜진 알람 수와 다음 시각 */
    private fun renderDailyMenu() {
        val on = DailyAlarms.all(this).filter { it.enabled }
        val next = on.minByOrNull { it.nextAt() }
        findViewById<TextView>(R.id.menuDailySub).text = if (next == null) {
            "근무와 상관없이 자유롭게 알람 만들기"
        } else {
            "켜진 알람 ${on.size}개 · 다음 ${next.repeatText()} ${next.time.hm()}"
        }
    }

    // ---------- 동기화와 화면 그리기 ----------

    private class Snapshot(
        val rows: List<AlarmRow>,
        val storedCount: Int,
        val registeredCount: Int,
        val week: List<AlarmRow?>,
    )

    /** 목록에서 누른 알람을 끌지 / 다시 켤지 물어본다 */
    private fun confirmToggle(row: AlarmRow) {
        val what = "${row.date.md()} (${row.date.dowKo()}) ${row.title} ${row.timeText.orEmpty()}"
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(if (row.skipped) "알람을 다시 켤까요?" else "이 알람을 끌까요?")
            .setMessage(
                if (row.skipped) "$what 알람을 다시 켜요."
                else "$what 알람만 꺼요. 다른 날 알람은 그대로 울려요.",
            )
            .setPositiveButton(if (row.skipped) "다시 켜기" else "끄기") { _, _ -> toggleSkip(row) }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 기상 알람 그날만 끄기 / 다시 켜기 */
    private fun toggleWakeSkip(row: AlarmRow) {
        val w = row.wake ?: return
        val app = applicationContext
        Thread {
            WakeAlarm.setActive(app, row.date, w.skipped)
            ShiftSync.sync(app)
            val snapshot = loadSnapshot(app)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (w.skipped) "${row.date.md()} 기상 알람을 다시 켰어요" else "${row.date.md()} 기상 알람을 껐어요",
                    Toast.LENGTH_SHORT,
                ).show()
                render(snapshot)
            }
        }.start()
    }

    /** 목록 가운데 기상 알람을 끌지 / 다시 켤지 */
    private fun confirmWakeToggle(row: AlarmRow) {
        val w = row.wake ?: return
        val what = "${row.date.md()} (${row.date.dowKo()}) ${w.kind.label} ${w.timeText}"
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(if (w.skipped) "기상 알람을 다시 켤까요?" else "이 기상 알람을 끌까요?")
            .setMessage(if (w.skipped) "$what 알람을 다시 켜요." else "$what 알람만 꺼요. 근무 알람은 그대로 울려요.")
            .setPositiveButton(if (w.skipped) "다시 켜기" else "끄기") { _, _ -> toggleWakeSkip(row) }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 그날 알람 끄기(건너뛰기) / 다시 켜기 */
    private fun toggleSkip(row: AlarmRow) {
        val app = applicationContext
        val undo = row.skipped
        Thread {
            if (undo) AlarmSkip.unskip(app, row.date) else AlarmSkip.skip(app, row.date)
            val snapshot = loadSnapshot(app)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (undo) "${row.date.md()} 알람을 다시 켰어요" else "${row.date.md()} 알람을 껐어요. 다른 날 알람은 그대로예요",
                    Toast.LENGTH_SHORT,
                ).show()
                render(snapshot)
            }
        }.start()
    }

    /** 백그라운드에서 동기화한 뒤 결과를 그린다. */
    private fun syncAndRefresh() {
        val app = applicationContext
        Thread {
            try {
                ShiftSync.sync(app)
                val snapshot = loadSnapshot(app)
                runOnUiThread { render(snapshot) }
            } catch (e: Throwable) {
                val detail = e.stackTraceToString().take(1500)
                runOnUiThread {
                    emptyText.visibility = View.VISIBLE
                    emptyText.text = "동기화 중 오류가 났어요:\n$detail"
                }
            }
        }.start()
    }

    private fun loadSnapshot(app: Context): Snapshot {
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        // 이번 주 월요일이 오늘보다 앞이면 그 전날(일요일 근무)까지 읽어야 주간 줄과 기상 알람이 맞는다
        val weekStart = today.with(java.time.DayOfWeek.MONDAY)
        val readFrom = minOf(today.minusDays(1), weekStart.minusDays(1))
        val allShifts = ShiftCalendar.readShifts(app, readFrom, today.plusDays(ShiftSync.DAYS_AHEAD))
        val wanted = allShifts.filterKeys { !it.isBefore(today) }
        val stored = AlarmStore.all(app)
        val skipped = SkipStore.all(app)

        // 야간 뒤 기상 알람
        fun wakeOf(date: LocalDate, shift: DayShift): WakeInfo? {
            val kind = WakeAlarm.kindFor(allShifts[date.minusDays(1)], shift) ?: return null
            val time = WakeAlarm.storedTime(app, date) ?: AlarmSettings.wakeTime(app, kind)
            return WakeInfo(
                kind = kind,
                timeText = time.hm(),
                registered = WakeAlarm.isRegistered(app, date),
                passed = AlarmScheduler.triggerMillis(date, time) <= now,
                skipped = WakeAlarm.isSkipped(app, date),
                disabled = !AlarmSettings.allOn(app),
                triggerMillis = AlarmScheduler.triggerMillis(date, time),
            )
        }

        fun buildRow(date: LocalDate, shift: DayShift): AlarmRow =
            if (shift.type == ShiftType.OFF) {
                AlarmRow(
                    date, shift.type, shift.title, null, registered = false, passed = false,
                    wake = wakeOf(date, shift),
                )
            } else {
                // 등록된 알람의 시각을, 아니면 현재 설정 시각을 보여 준다
                val time = stored[date]?.takeIf { it.type == shift.type }?.time
                    ?: AlarmSettings.timeOf(app, shift.type)
                val registered = AlarmScheduler.isRegistered(app, date, shift.type)
                val trigger = time?.let { AlarmScheduler.triggerMillis(date, it) }
                val passed = trigger != null && trigger <= now
                AlarmRow(
                    date, shift.type, shift.title, time?.hm(), registered, passed, date in skipped, trigger,
                    disabled = !AlarmSettings.isEnabled(app, shift.type),
                    wake = wakeOf(date, shift),
                )
            }

        val rows = wanted.toSortedMap().map { (date, shift) -> buildRow(date, shift) }
        // 이번 주 월~일 (지난 요일도 보여 준다)
        val week = (0L..6L).map { off ->
            val d = weekStart.plusDays(off)
            allShifts[d]?.let { buildRow(d, it) }
        }

        val registeredCount = stored.values.count {
            AlarmScheduler.isRegistered(app, it.date, it.type)
        }
        return Snapshot(rows, stored.size, registeredCount, week)
    }

    private fun render(s: Snapshot) {
        // 다음 근무 알람: 지나지 않은 첫 DAY/NIGHT (건너뛴 날도 보여 줘서 다시 켤 수 있게)
        val shiftNext = s.rows.filter {
            it.type != ShiftType.OFF && !it.passed && !it.disabled && it.triggerMillis != null
        }.map { NextAlarm(it, false, it.title, it.timeText.orEmpty(), it.skipped, it.triggerMillis!!) }
        val wakeNext = s.rows.mapNotNull { r ->
            r.wake?.takeIf { !it.passed && !it.disabled && !it.skipped }   // 꺼진 기상 알람은 위 카드에 안 보여 준다
                ?.let { NextAlarm(r, true, it.kind.label, it.timeText, it.skipped, it.triggerMillis) }
        }
        next = (shiftNext + wakeNext).minByOrNull { it.triggerMillis }

        // 인사: 다가오는 첫 근무
        val upcoming = s.rows.firstOrNull { it.type != ShiftType.OFF && !it.passed }
        greetText.text = if (upcoming == null) {
            "다가오는 근무가 없어요"
        } else {
            val word = upcoming.type.name
            SpannableStringBuilder("다음 근무는 $word").apply {
                setSpan(
                    ForegroundColorSpan(color(R.color.brown)),
                    length - word.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }

        // 다음 알람
        val n = next
        if (n == null) {
            nextDateText.text = "예약된 알람이 없어요"
            nextTimeText.text = "--:--"
            skipButton.visibility = View.GONE
        } else {
            nextDateText.text = "${n.row.date.md()} (${n.row.date.dowKo()}) ${n.title}"
            nextTimeText.text = n.timeText.orEmpty()
            nextTimeText.alpha = if (n.skipped) 0.45f else 1f
            skipButton.visibility = View.VISIBLE
            skipButton.text = if (n.skipped) "건너뛰기 취소 · 알람 다시 켜기" else "일찍 일어났어요 · 이번 알람 건너뛰기"
        }

        // 시스템 등록 상태
        val (ok, label) = when {
            !AlarmSettings.allOn(this) -> false to "전체 알람 꺼짐"
            n != null && n.skipped -> false to "이번 알람 건너뜀"
            s.storedCount == 0 -> false to "등록된 알람 없음"
            s.registeredCount == s.storedCount -> true to "시스템 등록 완료"
            s.registeredCount == 0 -> false to "등록 안 됨"
            else -> false to "일부만 등록 (${s.registeredCount}/${s.storedCount})"
        }
        regIcon.setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_warn)
        regText.text = label

        renderWeek(s.week)

        // 예약 알람 목록
        listAdapter.submit(s.rows)
        // 5줄 이하면 내용만큼, 그보다 많으면 360dp 안에서 스크롤
        val maxPx = (360 * resources.displayMetrics.density).toInt()
        alarmList.layoutParams = alarmList.layoutParams.apply {
            height = if (s.rows.size > 5) maxPx else android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        }
        emptyText.visibility = if (s.rows.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = if (Perms.calendar(this)) "캘린더에서 근무 일정을 찾지 못했어요"
        else "캘린더 권한을 허용하면 근무 일정을 읽어 와요"

        refreshLive()
    }

    /** 이번 주 교대 가로 줄: 월~일, 오늘은 연한 파랑으로 채우고 지난 날은 흐리게 */
    private fun renderWeek(week: List<AlarmRow?>) {
        val today = LocalDate.now()
        val cellIds = listOf(
            R.id.weekDay0, R.id.weekDay1, R.id.weekDay2, R.id.weekDay3,
            R.id.weekDay4, R.id.weekDay5, R.id.weekDay6,
        )
        week.forEachIndexed { i, row ->
            val cell = findViewById<View>(cellIds[i])
            val date = today.with(java.time.DayOfWeek.MONDAY).plusDays(i.toLong())
            val dow = cell.findViewById<TextView>(R.id.cellDow)
            val dateText = cell.findViewById<TextView>(R.id.cellDate)
            val chip = cell.findViewById<TextView>(R.id.cellChip)
            val time = cell.findViewById<TextView>(R.id.cellTime)
            val isToday = date == today
            dow.text = if (isToday) "${date.dowKo()} · 오늘" else date.dowKo()
            dateText.text = date.dayOfMonth.toString()
            cell.backgroundTintList =
                ColorStateList.valueOf(color(if (isToday) R.color.tint else R.color.card))
            cell.alpha = if (date.isBefore(today)) 0.5f else 1f
            dateText.setTextColor(color(if (isToday) R.color.brown else R.color.ink))
            dow.setTextColor(color(if (isToday) R.color.brown else R.color.muted))
            if (row == null) {
                chip.text = "—"
                chip.backgroundTintList = ColorStateList.valueOf(color(R.color.off_tint))
                chip.setTextColor(color(R.color.off_fg))
                time.text = "—"
            } else {
                chip.text = row.type.name
                chip.backgroundTintList = ColorStateList.valueOf(color(ShiftLook.tint(row.type)))
                chip.setTextColor(color(ShiftLook.fg(row.type)))
                time.text = row.timeText ?: "—"
            }
        }
    }

    private fun refreshLive() {
        // 다음 알람까지 남은 시간
        nextSubText.text = next?.let { n ->
            if (n.skipped) {
                if (n.wake) "이 기상 알람은 울리지 않아요. 근무 알람은 그대로예요"
                else "이 날은 울리지 않아요. 다음 근무 알람은 그대로예요"
            } else remainingText(n.triggerMillis)
        }
            ?: "캘린더에 DAY / NIGHT 일정이 있는지 확인해 주세요"

        // 권한 상태 칩
        chip(R.id.permCalendar, Perms.calendar(this), required = true, "캘린더", "캘린더 권한 필요")
        chip(R.id.permNotify, Perms.notifications(this), required = true, "알림", "알림 권한 필요")
        chip(R.id.permScreen, Perms.alarmScreen(this), required = false, "큰 알람 화면", "큰 알람 화면 필요")
        chip(R.id.permBattery, Perms.battery(this), required = false, "배터리 제외", "배터리 제외 필요")
        fixButton.visibility = if (Perms.allGood(this)) View.GONE else View.VISIBLE
    }

    /** "내일 · 5시간 12분 30초 뒤 울려요" */
    private fun remainingText(trigger: Long): String {
        val left = trigger - System.currentTimeMillis()
        if (left <= 0) return "곧 울려요"
        val days = ChronoUnit.DAYS.between(LocalDate.now(), java.time.Instant.ofEpochMilli(trigger)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate())
        val dayWord = when (days) {
            0L -> "오늘"
            1L -> "내일"
            2L -> "모레"
            else -> "${days}일 뒤"
        }
        // 초 단위는 남은 시간을 눌러 켰을 때만 (화면은 1초마다 새로 그린다)
        val totalSec = (left + 999) / 1000
        val d = totalSec / 86_400
        val h = totalSec % 86_400 / 3_600
        val m = totalSec % 3_600 / 60
        val sec = totalSec % 60
        val until = if (showSeconds()) {
            when {
                d > 0 -> "${d}일 ${h}시간 ${m}분 ${sec}초 뒤"
                h > 0 -> "${h}시간 ${m}분 ${sec}초 뒤"
                m > 0 -> "${m}분 ${sec}초 뒤"
                else -> "${sec}초 뒤"
            }
        } else {
            val mins = (totalSec + 59) / 60          // 분 단위는 올림 (59초 남으면 1분)
            val hh = mins / 60
            val mm = mins % 60
            when {
                hh >= 24 -> "${hh / 24}일 ${hh % 24}시간 뒤"
                hh > 0 -> "${hh}시간 ${mm}분 뒤"
                else -> "${maxOf(1, mm)}분 뒤"
            }
        }
        return "$dayWord · $until 울려요"
    }

    private fun chip(id: Int, good: Boolean, required: Boolean, okText: String, badText: String) {
        val root = findViewById<View>(id)
        val icon = root.findViewById<ImageView>(R.id.chipIcon)
        val text = root.findViewById<TextView>(R.id.chipText)
        val (bg, fg, iconRes) = when {
            good -> Triple(R.color.ok_bg, R.color.ok_fg, R.drawable.ic_check)
            required -> Triple(R.color.bad_bg, R.color.bad_fg, R.drawable.ic_x)
            else -> Triple(R.color.warn_bg, R.color.warn_fg, R.drawable.ic_warn)
        }
        root.backgroundTintList = ColorStateList.valueOf(color(bg))
        icon.setImageResource(iconRes)
        icon.imageTintList = ColorStateList.valueOf(color(fg))
        text.text = if (good) okText else badText
        text.setTextColor(color(fg))
    }

    private fun showSeconds() =
        getSharedPreferences(UI_PREFS, MODE_PRIVATE).getBoolean(KEY_SECONDS, false)

    companion object {
        private const val UI_PREFS = "ui_prefs"
        private const val KEY_SECONDS = "show_seconds"
    }
}
