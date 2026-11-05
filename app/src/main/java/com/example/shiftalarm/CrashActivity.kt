package com.example.shiftalarm

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * 지난번 오류 내용을 보여 주는 화면.
 * 메인 화면이 열자마자 꺼지는 경우에도 보이도록, 레이아웃 파일이나 테마 없이 코드로만 만든다.
 */
class CrashActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = CrashLog.last(this) ?: "기록된 오류가 없습니다"
        val pad = (16 * resources.displayMetrics.density).toInt()

        val title = TextView(this).apply {
            text = "지난번에 앱이 오류로 꺼졌습니다.\n이 화면을 캡처해서 보내 주세요."
            textSize = 18f
            setTextColor(Color.BLACK)
        }
        val body = TextView(this).apply {
            text = report
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setTextIsSelectable(true)
            setPadding(0, pad, 0, pad)
        }
        val button = Button(this).apply {
            text = "기록 지우고 앱 열기"
            setOnClickListener {
                CrashLog.clear(this@CrashActivity)
                startActivity(Intent(this@CrashActivity, MainActivity::class.java))
                finish()
            }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.WHITE)
            addView(title)
            addView(button)
            addView(body)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.WHITE)
            addView(column)
        })
    }
}
