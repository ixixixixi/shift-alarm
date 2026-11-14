package com.example.shiftalarm

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView

/**
 * 교대 달력 가로 줄 (옆으로 밀어 주 단위로 넘기는 목록).
 *
 * 높이를 "모든 주 가운데 가장 키 큰 주"에 맞춘다.
 *
 * 보통의 가로 RecyclerView는 높이를 지금 보이는 페이지에 맞춰 한 번 정하고, 옆으로 넘겨도 다시 재지 않는다.
 * 그래서 기상·일상 줄이 없는 주를 보다가 그런 줄이 있는 주로 넘기면, 그 줄이 들어갈 자리가 없어 잘려 안 보였다.
 * (예: 15일 기상 알람을 끄면 이번 주에 기상 줄이 없어 한 줄 낮게 잡히고, 다음 주 16일의 "기상 14:05"가 사라졌다.
 *  15일 기상을 켜면 이번 주 높이에 그 한 줄이 들어가서 16일도 보였다.)
 */
class WeekPagerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.recyclerview.R.attr.recyclerViewStyle,
) : RecyclerView(context, attrs, defStyleAttr) {

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val weeks = adapter as? WeekPagerAdapter
        val widthKnown = MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED
        val heightFixedByParent = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
        val tallest = if (weeks != null && widthKnown && !heightFixedByParent) {
            weeks.tallestPageHeight(this, MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight)
        } else {
            0
        }
        if (tallest <= 0) {
            // 아직 내용이 없거나 바깥에서 높이를 정해 준 경우: 원래 방식 그대로
            super.onMeasure(widthSpec, heightSpec)
            return
        }
        var height = tallest + paddingTop + paddingBottom
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) {
            height = minOf(height, MeasureSpec.getSize(heightSpec))
        }
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}
