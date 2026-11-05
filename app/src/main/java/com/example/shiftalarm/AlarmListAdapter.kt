package com.example.shiftalarm

import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.time.LocalDate

/** 예약 알람 목록의 한 줄 */
data class AlarmRow(
    val date: LocalDate,
    val type: ShiftType,
    val title: String,
    val timeText: String?,    // OFF면 null
    val registered: Boolean,  // AlarmManager에 실제로 걸려 있는지
    val passed: Boolean,      // 오늘 이미 지난 시각인지
) {
    fun text(): String {
        val head = "${date.md()} $title"
        return when {
            type == ShiftType.OFF -> "❌ $head\n알람 없음"
            registered -> "✅ $head\n${timeText.orEmpty()}"
            passed -> "⏹ $head\n${timeText.orEmpty()} (지난 시각)"
            else -> "❌ $head\n${timeText.orEmpty()} 등록 안됨"
        }
    }
}

class AlarmListAdapter : RecyclerView.Adapter<AlarmListAdapter.Holder>() {

    private var rows: List<AlarmRow> = emptyList()

    fun submit(newRows: List<AlarmRow>) {
        rows = newRows
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val pad = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 6f, parent.resources.displayMetrics,
        ).toInt()
        val view = TextView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            textSize = 15f
            setPadding(0, pad, 0, pad)
        }
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.text.text = rows[position].text()
    }

    override fun getItemCount(): Int = rows.size

    class Holder(val text: TextView) : RecyclerView.ViewHolder(text)
}
