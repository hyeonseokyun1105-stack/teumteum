package app.teumteum

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.widget.ScrollView
import android.widget.TextView

/**
 * 글이 짧으면 글자를 키워 화면을 채우는 스크롤 칸. 스크롤이 생기지 않는 가장 큰 크기를 고르고, 원래 크기보다 줄이지는 않는다.
 * 자리를 재는 단계에서 크기를 정하므로 그리기를 미루지 않고, 글자가 커지는 모습도 보이지 않는다.
 */
class FitScrollView(context: Context, attrs: AttributeSet?) : ScrollView(context, attrs) {
    /** 크기를 바꿀 글자 칸과 원래 크기. */
    private val sizes by lazy {
        listOf(R.id.title, R.id.body, R.id.example, R.id.summary)
            .map { id -> findViewById<TextView>(id).let { it to it.textSize } }
    }
    private var fittedWidth = -1
    private var fittedHeight = -1

    /** 글이 바뀌었으니 크기를 다시 정한다. */
    fun refit() {
        fittedWidth = -1
        requestLayout()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = MeasureSpec.getSize(heightSpec)
        // 글이나 자리가 바뀌었을 때만 다시 정한다. 매번 하면 자리를 재는 일이 끝나지 않는다.
        if (height > 0 && (width != fittedWidth || height != fittedHeight)) {
            fittedWidth = width
            fittedHeight = height
            // 큰 크기부터 반씩 좁혀 가며 찾는다. 여덟 단계를 세 번 안팎으로 끝낸다.
            var low = 0
            var high = STEPS
            while (low < high) {
                val middle = (low + high + 1) / 2
                if (heightAt(middle, width) <= height) low = middle else high = middle - 1
            }
            scale(low)
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    private fun scale(step: Int) {
        for ((view, size) in sizes) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * (1 + step * 0.05f))
    }

    private fun heightAt(step: Int, width: Int): Int {
        scale(step)
        val inside = getChildAt(0)
        inside.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        return inside.measuredHeight
    }

    private companion object {
        /** 5%씩 일곱 번, 최대 1.35배. */
        const val STEPS = 7
    }
}
