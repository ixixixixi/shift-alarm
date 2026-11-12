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
 */
class WeekPagerAdapter(
    private val onChipClick: (AlarmRow) -> Unit,
) : RecyclerView.Adapter<WeekPagerAdapter.Holder>() {

    data class Page(val start: LocalDate, val cells: List<AlarmRow?>)

    private var pages: List<Page> = emptyList()

    fun submit(p: List<Page>) {
        pages = p
        notifyDataSetChanged()
    }

    fun pageStart(position: Int): LocalDate? = pages.getOrNull(position)?.start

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
            }
        }
    }
}
