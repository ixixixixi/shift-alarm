package com.example.shiftalarm

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.LocalDate

/** 동기화 로그 화면: 날짜마다 마지막 기록을 카드로, 날짜를 누르면 그날 기록 전체 */
class LogActivity : AppCompatActivity() {

    private val adapter = LogAdapter { date -> showDay(date) }
    private lateinit var note: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)

        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "동기화 로그"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        header.findViewById<TextView>(R.id.headerAction).apply {
            text = "지금 동기화"
            visibility = View.VISIBLE
            setOnClickListener { syncAndRefresh() }
        }

        note = findViewById(R.id.logNote)
        findViewById<RecyclerView>(R.id.logList).apply {
            layoutManager = LinearLayoutManager(this@LogActivity)
            adapter = this@LogActivity.adapter
        }
    }

    override fun onResume() {
        super.onResume()
        syncAndRefresh()
    }

    private fun syncAndRefresh() {
        note.text = "동기화 중..."
        val app = applicationContext
        Thread {
            val result = runCatching {
                ShiftSync.sync(app)
                SyncLog.prune(app)
                SyncLog.latestPerDate(app)
            }
            runOnUiThread {
                result.onSuccess { items ->
                    adapter.submit(items)
                    note.text = if (items.isEmpty()) {
                        "아직 기록이 없어요."
                    } else {
                        "날짜마다 마지막으로 바뀐 내용만 보여요. 날짜를 누르면 그날 기록을 모두 볼 수 있어요."
                    }
                }.onFailure { e ->
                    note.text = "동기화 중 오류가 났어요:\n${e.stackTraceToString().take(1500)}"
                }
            }
        }.start()
    }

    /** 그날 기록 전체를 창으로 보여 준다. 먼저 기록된 것이 위. */
    private fun showDay(date: LocalDate) {
        val all = SyncLog.forDate(this, date)
        val body = if (all.isEmpty()) {
            "기록이 없어요"
        } else {
            all.joinToString("\n\n") { item ->
                val head = if (item.tag.isEmpty()) "" else "${item.tag} · "
                "${item.recordedAt.clock("MM/dd HH:mm")}\n$head${item.message}"
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("${date.md()} (${date.dowKo()}) 기록 ${all.size}개")
            .setMessage(body)
            .setPositiveButton("닫기", null)
            .show()
    }

    private class LogAdapter(
        private val onPick: (LocalDate) -> Unit,
    ) : RecyclerView.Adapter<LogAdapter.Holder>() {
        private var items: List<Pair<SyncLog.Item, Int>> = emptyList()

        fun submit(newItems: List<Pair<SyncLog.Item, Int>>) {
            items = newItems
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_log, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val (item, count) = items[position]
            val ctx = holder.itemView.context
            val type = ShiftType.fromTitle(item.tag)
            holder.itemView.setOnClickListener { onPick(item.date) }

            holder.date.text = item.date.md()
            holder.dow.text = item.date.dowKo()
            holder.msg.text = item.message
            val more = if (count > 1) " · 기록 ${count}개, 눌러서 보기" else ""
            holder.at.text = "기록 ${item.recordedAt.clock("MM/dd HH:mm")}$more"

            if (item.tag.isEmpty()) {
                holder.tag.visibility = View.GONE
            } else {
                holder.tag.visibility = View.VISIBLE
                holder.tag.text = item.tag
                val bg = type?.let { ShiftLook.tint(it) } ?: R.color.off_tint
                val fg = type?.let { ShiftLook.tagFg(it) } ?: R.color.ink_soft
                holder.tag.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bg))
                holder.tag.setTextColor(ContextCompat.getColor(ctx, fg))
            }
        }

        override fun getItemCount(): Int = items.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val date: TextView = view.findViewById(R.id.logDate)
            val dow: TextView = view.findViewById(R.id.logDow)
            val tag: TextView = view.findViewById(R.id.logTag)
            val msg: TextView = view.findViewById(R.id.logMsg)
            val at: TextView = view.findViewById(R.id.logAt)
        }
    }
}
