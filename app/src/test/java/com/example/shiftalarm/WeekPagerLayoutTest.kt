package com.example.shiftalarm

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * 교대 달력(옆으로 밀어 주 단위로 넘기는 줄)의 화면 배치 검사.
 *
 * 실제 메인 화면 레이아웃(activity_main)을 휴대폰 화면 크기(1080x2340)로 배치해 보고,
 * 다른 주로 넘겼을 때 칸 아래의 "기상 14:05" · "일상 09:00" 줄이 잘리지 않는지 확인한다.
 *
 * 배경: 15일 기상 알람을 끄면 다음 주 16일의 기상 줄이 달력에서 안 보이던 문제.
 * 가로 목록은 높이를 "지금 보이는 주"에 맞춰 한 번 정하고 옆으로 넘겨도 다시 재지 않는다.
 * 그래서 기상 줄이 없는 주를 보다가 기상 줄이 있는 주로 넘기면 그 줄이 들어갈 자리가 없었다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeekPagerLayoutTest {

    private lateinit var screen: View
    private lateinit var pager: RecyclerView
    private lateinit var adapter: WeekPagerAdapter

    /** 달력 0번 주의 월요일. 기본은 오늘이 들어 있지 않은 2주 뒤부터라서 "오늘" 표시가 섞이지 않는다 */
    private var firstMonday: LocalDate = LocalDate.now().with(DayOfWeek.MONDAY).plusWeeks(2)

    private fun monday(page: Int): LocalDate = firstMonday.plusWeeks(page.toLong())

    @Before
    fun setUp() {
        openScreen()
    }

    /**
     * 메인 화면을 연다. 앱에서는 달력 내용(캘린더 읽기)이 도착하기 전에 빈 화면이 먼저 한 번 그려지므로,
     * 기본으로 그 순서를 따른다.
     */
    private fun openScreen(emptyFrameFirst: Boolean = true) {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_ShiftAlarm)
        screen = LayoutInflater.from(context).inflate(R.layout.activity_main, null)
        adapter = WeekPagerAdapter(onChipClick = {})
        pager = screen.findViewById(R.id.weekPager)
        connect(pager)
        if (emptyFrameFirst) layoutScreen()
    }

    /** 메인 화면과 같은 방식으로 달력 줄을 꾸민다 (가로 방향, 한 페이지가 한 주) */
    private fun connect(list: RecyclerView) {
        list.layoutManager = LinearLayoutManager(list.context, LinearLayoutManager.HORIZONTAL, false)
        list.adapter = adapter
    }

    // ---------- 달력 내용 만들기 ----------

    private val wakeOn = WakeInfo(
        kind = WakeAlarm.Kind.AFTER,
        time = LocalTime.of(14, 5),
        timeText = "14:05",
        registered = true,
        passed = false,
        skipped = false,
        disabled = false,
        triggerMillis = Long.MAX_VALUE,
    )
    private val wakeOff = wakeOn.copy(registered = false, skipped = true)

    private val plainWeek = "OFF OFF DAY DAY OFF OFF NIGHT"

    /** 한 주치 칸. shifts는 월~일 근무, wakes는 "요일 번호(월=0) → 그날 기상 알람" */
    private fun week(
        page: Int,
        shifts: String,
        wakes: Map<Int, WakeInfo> = emptyMap(),
        dailies: Map<LocalDate, DailyAlarm> = emptyMap(),
    ): WeekPagerAdapter.Page {
        val start = monday(page)
        val cells = shifts.split(" ").mapIndexed { i, name ->
            val type = ShiftType.valueOf(name)
            AlarmRow(
                date = start.plusDays(i.toLong()),
                type = type,
                title = name,
                timeText = when (type) {
                    ShiftType.DAY -> "05:30"
                    ShiftType.NIGHT -> "17:30"
                    ShiftType.OFF -> null
                },
                registered = type != ShiftType.OFF,
                passed = false,
                wake = wakes[i],
            )
        }
        return WeekPagerAdapter.Page(start, cells, dailies)
    }

    /**
     * 사용자가 겪은 상황 그대로 (앱처럼 6주치):
     * 1번 주(보고 있던 주)는 일요일 NIGHT의 기상 알람이 꺼져 있어 기상 줄이 없고,
     * 2번 주(다음 주)는 월요일 OFF에 "기상 14:05"가 켜져 있다.
     */
    private fun reportedCase(
        nextWeekWake: WakeInfo = wakeOn,
        dailies: Map<LocalDate, DailyAlarm> = emptyMap(),
    ): List<WeekPagerAdapter.Page> = listOf(
        week(0, plainWeek, dailies = dailies),
        week(1, "OFF DAY DAY OFF NIGHT NIGHT NIGHT", wakes = mapOf(6 to wakeOff), dailies = dailies),
        week(2, plainWeek, wakes = mapOf(0 to nextWeekWake), dailies = dailies),
        week(3, plainWeek, dailies = dailies),
        week(4, plainWeek, dailies = dailies),
        week(5, plainWeek, dailies = dailies),
    )

    private fun dailyAt(date: LocalDate) =
        mapOf(date to DailyAlarm(id = 1, time = LocalTime.of(9, 0), date = date))

    // ---------- 화면 배치 · 넘기기 ----------

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)

    private val anyHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

    /** 화면 전체를 배치한다 (기기에서 화면을 그릴 때와 같은 순서: 재기 → 자리 잡기) */
    private fun layoutScreen() {
        screen.measure(exactly(SCREEN_WIDTH), exactly(SCREEN_HEIGHT))
        screen.layout(0, 0, SCREEN_WIDTH, SCREEN_HEIGHT)
    }

    /** 메인 화면이 내용을 그릴 때와 같은 순서: 달력에 내용을 넘기고, 처음이면 1번 주를 보여 준다 */
    private fun show(pages: List<WeekPagerAdapter.Page>, firstTime: Boolean = true) {
        adapter.submit(pages)
        if (firstTime) pager.scrollToPosition(1)
        layoutScreen()
    }

    private fun currentPage() = (pager.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()

    /** 옆으로 밀어 다른 주로 넘긴다. 실제 기기처럼, 넘기는 동안에는 화면 높이를 다시 재지 않는다 */
    private fun swipeTo(page: Int) {
        pager.scrollBy((page - currentPage()) * pager.width, 0)
        assertEquals("${page}번 주로 넘어가야 한다", page, currentPage())
        assertEquals("${page}번 주가 달력 줄에 딱 맞게 와야 한다", 0, pageView(page).left)
    }

    /** 지금 화면에 그려져 있는 그 주 */
    private fun pageView(page: Int): View =
        pager.layoutManager!!.findViewByPosition(page) ?: throw AssertionError("${page}번 주가 화면에 없다")

    /** 그 주를 높이 제한 없이 따로 재 본 것: 잘리지 않았을 때의 원래 크기 */
    private fun unclipped(page: Int): View {
        val holder = adapter.onCreateViewHolder(pager, 0)
        adapter.onBindViewHolder(holder, page)
        holder.itemView.measure(exactly(pager.width), anyHeight)
        return holder.itemView
    }

    private val cellIds = listOf(
        R.id.weekCell0, R.id.weekCell1, R.id.weekCell2, R.id.weekCell3,
        R.id.weekCell4, R.id.weekCell5, R.id.weekCell6,
    )

    /** 한 주 안에서 day요일(월=0) 칸의 기상 줄(cellWake) 또는 일상 줄(cellDaily) */
    private fun line(weekPage: View, day: Int, id: Int): TextView =
        weekPage.findViewById<View>(cellIds[day]).findViewById(id)

    /** 달력 줄 맨 위에서부터 잰, 그 글자 줄의 아래 끝 위치 */
    private fun bottomInsidePager(v: View): Int {
        var y = v.bottom
        var above: ViewParent? = v.parent
        while (above != null && above !== pager) {
            val box = above as View
            y += box.top
            above = box.getParent()
        }
        return y
    }

    /** page번 주 day요일 칸의 줄(id)이 잘리지 않고 온전히 그려졌는지 */
    private fun assertLineFullyDrawn(page: Int, day: Int, id: Int, text: String) {
        val drawnPage = pageView(page)
        val drawn = line(drawnPage, day, id)
        val fullPage = unclipped(page)
        val full = line(fullPage, day, id)

        assertEquals("'$text' 줄이 켜져 있어야 한다", View.VISIBLE, drawn.visibility)
        assertEquals(text, drawn.text.toString())
        assertTrue("검사 환경 확인: 글자 한 줄의 높이는 0보다 커야 한다", full.measuredHeight > 0)
        assertEquals("'$text' 줄이 눌려서 안 보인다 (줄 높이)", full.measuredHeight, drawn.height)
        assertEquals(
            "그 주가 원래 높이보다 낮게 그려졌다 (아래 줄이 잘린다)",
            fullPage.measuredHeight, drawnPage.height,
        )
        assertTrue("'$text' 줄이 달력 줄 아래로 삐져나갔다", bottomInsidePager(drawn) <= pager.height)
    }

    // ---------- 원인 확인 (대조 검사) ----------

    /** 메인 화면의 달력 줄을, 고치기 전과 같은 보통 가로 목록으로 바꿔 끼운다 (같은 자리, 같은 크기 설정) */
    private fun replacePagerWithOrdinaryList() {
        val parent = pager.parent as ViewGroup
        val index = parent.indexOfChild(pager)
        val params = pager.layoutParams
        pager.adapter = null
        parent.removeViewAt(index)
        pager = RecyclerView(parent.context)
        parent.addView(pager, index, params)
        connect(pager)
        layoutScreen()   // 내용이 오기 전의 빈 화면
    }

    /**
     * 고치기 전과 같은 보통 가로 목록을 쓰면 문제가 그대로 나타나는지 확인한다.
     * 이 검사가 통과한다는 것은 원인이 달력 줄 높이였다는 뜻이다:
     * 알람은 켜져 있고 글자도 들어 있는데, 높이가 모자라 화면에서만 안 보인다.
     */
    @Test
    fun cause_ordinaryHorizontalListCutsOffWakeLineOfNextWeek() {
        replacePagerWithOrdinaryList()
        show(reportedCase())
        swipeTo(2)

        val drawnPage = pageView(2)
        val drawn = line(drawnPage, 0, R.id.cellWake)
        val fullPage = unclipped(2)
        val full = line(fullPage, 0, R.id.cellWake)

        assertEquals(View.VISIBLE, drawn.visibility)
        assertEquals("기상 14:05", drawn.text.toString())
        assertTrue("검사 환경 확인: 글자 한 줄의 높이는 0보다 커야 한다", full.measuredHeight > 0)
        assertTrue(
            "보통 가로 목록에서는 다음 주가 원래보다 낮게 그려져야 한다 (보고 있던 주 높이에 묶인다)",
            drawnPage.height < fullPage.measuredHeight,
        )
        assertTrue("그래서 기상 줄이 눌려 사라져야 한다", drawn.height < full.measuredHeight)
    }

    // ---------- 고친 화면 ----------

    /** 사용자가 겪은 상황: 15일 기상이 꺼져 있어도 다음 주 16일의 기상 줄이 보여야 한다 */
    @Test
    fun wakeLineOfNextWeekIsShownEvenWhenThisWeekHasNone() {
        show(reportedCase())
        assertEquals(
            "보고 있던 주는 기상이 꺼져 있어 기상 줄이 없다",
            View.GONE, line(pageView(1), 6, R.id.cellWake).visibility,
        )

        swipeTo(2)
        assertLineFullyDrawn(page = 2, day = 0, id = R.id.cellWake, text = "기상 14:05")
    }

    /** 같은 문제가 날짜별 일상 알람 줄에도 있었다: 다른 주의 "일상 09:00"도 보여야 한다 */
    @Test
    fun dailyLineOfNextWeekIsShown() {
        val wednesday = monday(2).plusDays(2)
        show(reportedCase(nextWeekWake = wakeOff, dailies = dailyAt(wednesday)))

        swipeTo(2)
        assertLineFullyDrawn(page = 2, day = 2, id = R.id.cellDaily, text = "일상 09:00")
    }

    /** 같은 날에 기상 줄과 일상 줄이 둘 다 있으면 두 줄 모두 보여야 한다 */
    @Test
    fun wakeAndDailyOnTheSameDayAreBothShown() {
        show(reportedCase(dailies = dailyAt(monday(2))))

        swipeTo(2)
        assertLineFullyDrawn(page = 2, day = 0, id = R.id.cellWake, text = "기상 14:05")
        assertLineFullyDrawn(page = 2, day = 0, id = R.id.cellDaily, text = "일상 09:00")
    }

    /** 달력 줄 높이는 가장 키 큰 주에 맞춰 한 가지로 유지된다 (주를 넘겨도 화면이 출렁이지 않는다) */
    @Test
    fun calendarKeepsOneHeightForAllWeeks() {
        show(reportedCase())
        val height = pager.height
        assertEquals("기상 줄이 있는 2번 주에 맞춘 높이여야 한다", unclipped(2).measuredHeight, height)

        for (page in listOf(2, 3, 2, 1, 0)) {
            swipeTo(page)
            assertEquals("${page}번 주로 넘겨도 높이는 그대로", height, pager.height)
        }
    }

    /** 기상 알람을 켜고 끄면 달력 높이가 따라 바뀌고, 보던 주는 그대로 유지된다 */
    @Test
    fun heightFollowsWhenWakeAlarmIsTurnedOnAndOff() {
        // 어느 주에도 기상 줄이 없을 때
        show(reportedCase(nextWeekWake = wakeOff))
        val low = pager.height
        assertEquals(unclipped(1).measuredHeight, low)

        // 1번 주를 보는 채로 다음 주 기상을 켠다 → 한 줄만큼 높아지고, 넘겨 보면 온전히 보인다
        show(reportedCase(), firstTime = false)
        assertTrue("기상 줄이 생기면 달력이 한 줄 높아져야 한다", pager.height > low)
        assertEquals("보던 주가 유지되어야 한다", 1, currentPage())
        swipeTo(2)
        assertLineFullyDrawn(page = 2, day = 0, id = R.id.cellWake, text = "기상 14:05")

        // 2번 주를 보는 채로 그 기상을 끈다 → 줄이 사라지고 높이도 돌아온다
        show(reportedCase(nextWeekWake = wakeOff), firstTime = false)
        assertEquals("보던 주가 유지되어야 한다", 2, currentPage())
        assertEquals(View.GONE, line(pageView(2), 0, R.id.cellWake).visibility)
        assertEquals("기상 줄이 없어지면 높이도 돌아와야 한다", low, pager.height)
    }

    /** 화면이 그려지기도 전에 달력 내용이 먼저 도착해도 똑같이 맞아야 한다 */
    @Test
    fun worksWhenContentArrivesBeforeTheFirstFrame() {
        openScreen(emptyFrameFirst = false)
        show(reportedCase())

        swipeTo(2)
        assertLineFullyDrawn(page = 2, day = 0, id = R.id.cellWake, text = "기상 14:05")
    }

    /**
     * 앱의 달력과 같은 범위(지난 주 ~ 4주 뒤, 오늘과 지난 날짜 포함)로, 어느 주로 넘겨도
     * 그 주가 원래 높이 그대로 그려지는지 확인한다. 주마다 기상·일상 줄 수가 달라도 잘리면 안 된다.
     */
    @Test
    fun everyWeekIsDrawnAtFullHeight_withTheRealCalendarRange() {
        firstMonday = LocalDate.now().with(DayOfWeek.MONDAY).minusWeeks(1)
        val dailies = dailyAt(monday(2).plusDays(2)) + dailyAt(monday(4).plusDays(1))
        val worked = "OFF DAY DAY OFF NIGHT NIGHT NIGHT"
        show(
            listOf(
                week(0, worked, dailies = dailies),
                week(1, worked, wakes = mapOf(6 to wakeOff), dailies = dailies),          // 이번 주: 기상 꺼짐
                week(2, plainWeek, wakes = mapOf(0 to wakeOn), dailies = dailies),        // 다음 주: 기상 + 수요일 일상
                week(3, plainWeek, dailies = dailies),
                week(4, plainWeek, wakes = mapOf(1 to wakeOn), dailies = dailies),        // 같은 날 기상 + 일상
                week(5, plainWeek, dailies = dailies),
            ),
        )

        for (page in listOf(1, 2, 3, 4, 5, 4, 3, 2, 1, 0)) {
            if (page != currentPage()) swipeTo(page)
            val drawn = pageView(page)
            assertEquals("${page}번 주가 원래 높이보다 낮게 그려졌다", unclipped(page).measuredHeight, drawn.height)
            assertTrue("${page}번 주가 달력 줄 아래로 삐져나갔다", drawn.bottom <= pager.height)
        }
    }

    private companion object {
        // 360dp x 780dp, 3배 밀도 화면
        const val SCREEN_WIDTH = 1080
        const val SCREEN_HEIGHT = 2340
    }
}
