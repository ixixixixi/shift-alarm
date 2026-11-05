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

/** 동기화 로그 화면: 가까운 날짜부터 카드로 보여 준다 */
class LogActivity : AppCompatActivity() {

    private val adapter = LogAdapter()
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
                SyncLog.items(app)
            }
            runOnUiThread {
                result.onSuccess { items ->
                    adapter.submit(items)
                    note.text = if (items.isEmpty()) "아직 기록이 없어요."
                    else "날짜마다 마지막으로 바뀐 내용만 보여요. 가까운 날짜부터."
                }.onFailure { e ->
                    note.text = "동기화 중 오류가 났어요:\n${e.stackTraceToString().take(1500)}"
                }
            }
        }.start()
    }

    private class LogAdapter : RecyclerView.Adapter<LogAdapter.Holder>() {
        private var items: List<SyncLog.Item> = emptyList()

        fun submit(newItems: List<SyncLog.Item>) {
            items = newItems
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_log, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            val type = ShiftType.fromTitle(item.tag)

            holder.date.text = item.date.md()
            holder.dow.text = item.date.dowKo()
            holder.msg.text = item.message
            holder.at.text = "기록 ${item.recordedAt.clock("MM/dd HH:mm")}"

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
