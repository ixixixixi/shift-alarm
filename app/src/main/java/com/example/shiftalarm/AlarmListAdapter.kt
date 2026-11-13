package com.example.shiftalarm

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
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
    val skipped: Boolean = false,  // 사용자가 건너뛰기한 날
    val triggerMillis: Long? = null,
    val disabled: Boolean = false,  // 알람 설정에서 이 종류(DAY/NIGHT)를 껐다
    val wake: WakeInfo? = null,     // 야간 뒤 기상 알람 (없는 날은 null)
)

/** 목록 줄 가운데에 보이는 기상 알람 */
data class WakeInfo(
    val kind: WakeAlarm.Kind,
    val time: java.time.LocalTime,
    val timeText: String,
    val registered: Boolean,
    val passed: Boolean,
    val skipped: Boolean,
    val disabled: Boolean,
    val triggerMillis: Long,
)

/** 11/06 금 */
fun LocalDate.mdDow(): String = "${md()} ${dowKo()}"

fun LocalDate.dowKo(): String = when (dayOfWeek.value) {
    1 -> "월"; 2 -> "화"; 3 -> "수"; 4 -> "목"; 5 -> "금"; 6 -> "토"; else -> "일"
}

/** 근무 종류별 아이콘·색 */
object ShiftLook {
    fun icon(type: ShiftType) = when (type) {
        ShiftType.DAY -> R.drawable.ic_sun
        ShiftType.NIGHT -> R.drawable.ic_moon
        ShiftType.OFF -> R.drawable.ic_coffee
    }

    fun tint(type: ShiftType) = when (type) {
        ShiftType.DAY -> R.color.day_tint
        ShiftType.NIGHT -> R.color.night_tint
        ShiftType.OFF -> R.color.off_tint
    }

    fun fg(type: ShiftType) = when (type) {
        ShiftType.DAY -> R.color.day_fg
        ShiftType.NIGHT -> R.color.night_fg
        ShiftType.OFF -> R.color.off_fg
    }

    /** 로그 태그 글자색 (태그 바탕 위에서 읽히도록 더 진하게) */
    fun tagFg(type: ShiftType) = when (type) {
        ShiftType.DAY -> R.color.day_tag
        ShiftType.NIGHT -> R.color.night_tag
        ShiftType.OFF -> R.color.ink_soft
    }
}

/** onToggle: "등록됨"/"꺼짐"을 눌렀을 때 (그 알람 끄기 / 다시 켜기) */
class AlarmListAdapter(
    private val onToggle: (AlarmRow) -> Unit,
    private val onWakeToggle: (AlarmRow) -> Unit = {},
) : RecyclerView.Adapter<AlarmListAdapter.Holder>() {

    private var rows: List<AlarmRow> = emptyList()

    fun submit(newRows: List<AlarmRow>) {
        rows = newRows
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_alarm, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        val ctx = holder.itemView.context
        fun color(id: Int) = ContextCompat.getColor(ctx, id)

        holder.tile.backgroundTintList = ColorStateList.valueOf(color(ShiftLook.tint(row.type)))
        holder.icon.setImageResource(ShiftLook.icon(row.type))
        holder.icon.imageTintList = ColorStateList.valueOf(color(ShiftLook.fg(row.type)))
        holder.date.text = row.date.mdDow()
        holder.title.text = row.title

        val (time, timeColor, state, stateColor) = when {
            row.type == ShiftType.OFF -> Quad("휴무", R.color.muted, "알람 없음", R.color.muted)
            row.passed -> Quad(row.timeText.orEmpty(), R.color.muted, "지난 시각", R.color.muted)
            row.disabled -> Quad(row.timeText.orEmpty(), R.color.muted, "설정에서 꺼짐", R.color.muted)
            row.skipped -> Quad(row.timeText.orEmpty(), R.color.muted, "꺼짐", R.color.warn_fg)
            row.registered -> Quad(row.timeText.orEmpty(), R.color.ink, "등록됨", R.color.ok_fg)
            else -> Quad(row.timeText.orEmpty(), R.color.ink, "등록 안 됨", R.color.bad_fg)
        }
        // 상태 글자 뒤 바탕색 (눌러 볼 수 있는 칸으로 보이게)
        val stateBg = when {
            row.type == ShiftType.OFF || row.passed || row.disabled -> android.R.color.transparent
            row.skipped -> R.color.warn_bg
            row.registered -> R.color.ok_bg
            else -> R.color.bad_bg
        }
        holder.state.backgroundTintList = ColorStateList.valueOf(color(stateBg))
        val tappable = row.type != ShiftType.OFF && !row.passed && !row.disabled
        holder.right.isClickable = tappable
        holder.right.isFocusable = tappable
        holder.right.setOnClickListener(if (tappable) View.OnClickListener { onToggle(row) } else null)
        holder.right.contentDescription = when {
            !tappable -> null
            row.skipped -> "${row.date.md()} 알람 다시 켜기"
            else -> "${row.date.md()} 알람 끄기"
        }
        holder.time.text = time
        holder.time.setTextColor(color(timeColor))
        holder.state.text = state
        holder.state.setTextColor(color(stateColor))
        bindWake(holder, row, ::color)
    }

    /** 가운데 "기상 13:00 / 등록됨" */
    private fun bindWake(holder: Holder, row: AlarmRow, color: (Int) -> Int) {
        val w = row.wake
        if (w == null) {
            holder.wake.visibility = View.GONE
            return
        }
        holder.wake.visibility = View.VISIBLE
        holder.wakeTime.text = "기상 ${w.timeText}"
        val (timeColor, state, stateColor, bg) = when {
            w.passed -> Quad4(R.color.muted, "지난 시각", R.color.muted, android.R.color.transparent)
            w.disabled -> Quad4(R.color.muted, "설정에서 꺼짐", R.color.muted, android.R.color.transparent)
            w.skipped -> Quad4(R.color.muted, "꺼짐", R.color.warn_fg, R.color.warn_bg)
            w.registered -> Quad4(R.color.night_tag, "등록됨", R.color.ok_fg, R.color.ok_bg)
            else -> Quad4(R.color.night_tag, "등록 안 됨", R.color.bad_fg, R.color.bad_bg)
        }
        holder.wakeTime.setTextColor(color(timeColor))
        holder.wakeState.text = state
        holder.wakeState.setTextColor(color(stateColor))
        holder.wakeState.backgroundTintList = ColorStateList.valueOf(color(bg))
        val tappable = !w.passed && !w.disabled
        holder.wake.isClickable = tappable
        holder.wake.isFocusable = tappable
        holder.wake.setOnClickListener(if (tappable) View.OnClickListener { onWakeToggle(row) } else null)
        holder.wake.contentDescription = "${row.date.md()} ${w.kind.label} ${w.timeText} $state"
    }

    private data class Quad4(val a: Int, val b: String, val c: Int, val d: Int)

    override fun getItemCount(): Int = rows.size

    private data class Quad(val a: String, val b: Int, val c: String, val d: Int)

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val tile: View = view.findViewById(R.id.rowTile)
        val icon: ImageView = view.findViewById(R.id.rowIcon)
        val date: TextView = view.findViewById(R.id.rowDate)
        val title: TextView = view.findViewById(R.id.rowTitle)
        val time: TextView = view.findViewById(R.id.rowTime)
        val state: TextView = view.findViewById(R.id.rowState)
        val right: View = view.findViewById(R.id.rowRight)
        val wake: View = view.findViewById(R.id.rowWake)
        val wakeTime: TextView = view.findViewById(R.id.rowWakeTime)
        val wakeState: TextView = view.findViewById(R.id.rowWakeState)
    }
}
