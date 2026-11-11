package com.example.shiftalarm

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 일상 알람 위젯을 놓을 때(또는 위젯 "설정"을 누를 때) 어떤 알람을 보여 줄지 고른다 */
class DailyWidgetConfigActivity : AppCompatActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // 뒤로 가기로 나가면 위젯을 놓지 않는다
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        setContentView(R.layout.activity_daily)
        findViewById<View>(R.id.dailyAllCard).visibility = View.GONE
        val header = findViewById<View>(R.id.header)
        header.findViewById<TextView>(R.id.headerTitle).text = "위젯에 보일 알람"
        header.findViewById<View>(R.id.backButton).setOnClickListener { finish() }
        findViewById<View>(R.id.dailyAdd).apply {
            (this as TextView).text = "＋ 새 알람 만들기"
            setOnClickListener { startActivity(Intent(this@DailyWidgetConfigActivity, DailyEditActivity::class.java)) }
        }
    }

    override fun onResume() {
        super.onResume()
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        render()
    }

    private fun render() {
        findViewById<TextView>(R.id.dailyEmpty).visibility = View.GONE
        val list = findViewById<LinearLayout>(R.id.dailyList)
        list.removeAllViews()
        val current = DailyWidget.choice(this, widgetId)

        // 맨 위: 자동 (가장 먼저 울릴 알람)
        addRow(list, 0, "자동", "가장 먼저", "가장 먼저 울릴 알람을 보여 줘요", current == DailyWidget.AUTO) { choose(DailyWidget.AUTO) }
        DailyAlarms.all(this).forEachIndexed { i, a ->
            addRow(list, i + 1, a.label, a.time.hm(), a.repeatText() + if (a.enabled) "" else " · 꺼짐", current == a.id) {
                choose(a.id)
            }
        }
    }

    private fun addRow(list: LinearLayout, index: Int, label: String, big: String, sub: String, picked: Boolean, onClick: () -> Unit) {
        val v = LayoutInflater.from(this).inflate(R.layout.item_daily, list, false)
        v.findViewById<View>(R.id.dailyDivider).visibility = if (index == 0) View.GONE else View.VISIBLE
        v.findViewById<TextView>(R.id.dailyLabel).apply {
            text = if (picked) "✓ 지금 보이는 알람" + if (label.isBlank()) "" else " · $label" else label
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
        }
        v.findViewById<TextView>(R.id.dailyTime).text = big
        v.findViewById<TextView>(R.id.dailyRepeat).text = sub
        v.findViewById<View>(R.id.dailySwitch).visibility = View.GONE
        v.findViewById<View>(R.id.dailyRow).setOnClickListener { onClick() }
        list.addView(v)
    }

    private fun choose(alarmId: Int) {
        DailyWidget.setChoice(this, widgetId, alarmId)
        DailyWidget.draw(this, widgetId)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }
}
