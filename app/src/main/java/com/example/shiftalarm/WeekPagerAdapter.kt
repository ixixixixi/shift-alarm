package com.example.shiftalarm

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.time.LocalDate

/**
 * 교대 달력 가로 줄: 한 페이지가 한 주(월~일).
 * DAY / NIGHT 글자(칩)를 누르면 그날 알람이 꺼졌다 켜진다.
 * 켜진 날은 칩이 진한 색으로 꽉 차고, 꺼진 날은 흐리게 보인다.
 * 날짜 칸을 누르면 그날 일상 알람을 만들거나 고친다.
 * 기상 알람과 일상 알람은 켜져 있을 때만 칸 아래에 작게 보인다 (꺼진 날은 안 보인다).
 */
class WeekPagerAdapter(
    private val onChipClick: (AlarmRow) -> Unit,
    private val onDateClick: (LocalDate, DailyAlarm?) -> Unit = { _, _ -> },
) : RecyclerView.Adapter<WeekPagerAdapter.Holder>() {

    data class Page(
        val start: LocalDate,
        val cells: List<AlarmRow?>,
        val dailies: Map<LocalDate, DailyAlarm> = emptyMap(),
    )

    private var pages: List<Page> = emptyList()

    fun submit(p: List<Page>) {
        pages = p
        contentVersion++
        notifyDataSetChanged()
    }

    fun pageStart(position: Int): LocalDate? = pages.getOrNull(position)?.start

    // ---------- 가장 키 큰 주의 높이 (WeekPagerView가 달력 줄 높이를 정할 때 쓴다) ----------

    private var contentVersion = 0
    private var measuredVersion = -1
    private var measuredWidth = -1
    private var tallest = 0
    /** 화면에 붙이지 않고 높이만 재 보는 연습용 페이지 */
    private var scratch: Holder? = null

    /**
     * 모든 주(페이지)를 주어진 너비로 재 보고, 그중 가장 큰 높이를 돌려준다.
     * 기상·일상 줄이 있는 주는 한두 줄 더 높다. 달력 줄을 이 높이로 잡아야 어느 주로 넘겨도 아래 줄이 잘리지 않는다.
     * 내용과 너비가 그대로면 다시 재지 않는다.
     */
    fun tallestPageHeight(parent: ViewGroup, width: Int): Int {
        if (pages.isEmpty() || width <= 0) return 0
        if (measuredVersion == contentVersion && measuredWidth == width) return tallest
        val holder = scratch ?: onCreateViewHolder(parent, 0).also { scratch = it }
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val anyHeight = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var max = 0
        for (page in pages) {
            holder.bind(page)
            holder.itemView.measure(widthSpec, anyHeight)
            max = maxOf(max, holder.itemView.measuredHeight)
        }
        tallest = max
        measuredVersion = contentVersion
        measuredWidth = width
        return max
    }

    override fun getItemCount() = pages.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.view_week_page, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(pages[position])
    }

    inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cellRoots = listOf(
            R.id.weekCell0, R.id.weekCell1, R.id.weekCell2, R.id.weekCell3,
            R.id.weekCell4, R.id.weekCell5, R.id.weekCell6,
        ).map { itemView.findViewById<View>(it) }

        private fun color(id: Int) = ContextCompat.getColor(itemView.context, id)

        fun bind(page: Page) {
            val today = LocalDate.now()
            page.cells.forEachIndexed { i, row ->
                val cell = cellRoots[i]
                val date = page.start.plusDays(i.toLong())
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

                chip.setOnClickListener(null)
                chip.isClickable = false
                when {
                    row == null -> {
                        chip.text = "—"
                        chip.backgroundTintList = ColorStateList.valueOf(color(R.color.off_tint))
                        chip.setTextColor(color(R.color.off_fg))
                        time.text = "—"
                        time.alpha = 1f
                    }
                    row.type == ShiftType.OFF -> {
                        chip.text = row.type.name
                        chip.backgroundTintList = ColorStateList.valueOf(color(R.color.off_tint))
                        chip.setTextColor(color(R.color.off_fg))
                        time.text = "—"
                        time.alpha = 1f
                    }
                    row.skipped || row.disabled -> {
                        // 꺼진 날: 흐리게
                        chip.text = row.type.name
                        chip.backgroundTintList = ColorStateList.valueOf(color(ShiftLook.tint(row.type)))
                        chip.setTextColor(color(R.color.off_fg))
                        time.text = row.timeText ?: "—"
                        time.alpha = 0.45f
                        if (!row.disabled && !date.isBefore(today)) {
                            chip.isClickable = true
                            chip.setOnClickListener { onChipClick(row) }
                        }
                    }
                    else -> {
                        // 켜진 날: 진한 색으로 꽉 채운다
                        chip.text = row.type.name
                        chip.backgroundTintList = ColorStateList.valueOf(color(ShiftLook.fg(row.type)))
                        chip.setTextColor(color(android.R.color.white))
                        time.text = row.timeText ?: "—"
                        time.alpha = 1f
                        if (!date.isBefore(today)) {
                            chip.isClickable = true
                            chip.setOnClickListener { onChipClick(row) }
                        }
                    }
                }

                // 기상 알람: 켜져 있을 때만 보인다 (꺼진 날·지난 알람은 아예 안 보인다)
                val wakeText = cell.findViewById<TextView>(R.id.cellWake)
                val w = row?.wake
                if (w != null && !w.skipped && !w.disabled && !w.passed) {
                    wakeText.visibility = View.VISIBLE
                    wakeText.text = "기상 ${w.timeText}"
                } else {
                    wakeText.visibility = View.GONE
                }

                // 그날 일상 알람: 켜져 있을 때만 보인다
                val dailyText = cell.findViewById<TextView>(R.id.cellDaily)
                val daily = page.dailies[date]
                if (daily != null && daily.enabled) {
                    dailyText.visibility = View.VISIBLE
                    dailyText.text = "일상 ${daily.time.hm()}"
                } else {
                    dailyText.visibility = View.GONE
                }

                // 날짜 칸을 누르면 그날 일상 알람 편집 (지난 날짜는 제외)
                cell.setOnClickListener(null)
                cell.isClickable = false
                if (!date.isBefore(today)) {
                    cell.isClickable = true
                    cell.setOnClickListener { onDateClick(date, daily) }
                }
            }
        }
    }
}
