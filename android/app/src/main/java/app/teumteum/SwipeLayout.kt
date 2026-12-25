package app.teumteum

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout

/** 위로 미는 손짓을 따라 움직이다가 충분히 밀면 닫는다. 글이 길어 스크롤이 남았으면 스크롤이 먼저지만, 글 아래쪽(버튼과 안내)에서 밀면 바로 닫는다. */
class SwipeLayout(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    var onClose: () -> Unit = {}
    private val config = ViewConfiguration.get(context)
    private var startX = 0f
    private var startY = 0f
    private var startScroll = 0
    private var fromBelow = false
    private val tracker = VelocityTracker.obtain()

    /** 스크롤하던 손짓이 닫기로 이어져도 속도를 알 수 있게, 손이 닿는 순간부터 화면 기준으로 잰다. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) tracker.clear()
        val screen = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
        tracker.addMovement(screen)
        screen.recycle()
        return super.dispatchTouchEvent(e)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.rawX
                startY = e.rawY
                val scroll = findViewById<View>(R.id.scroll)
                startScroll = scroll.scrollY
                val at = IntArray(2).also(scroll::getLocationInWindow)
                val me = IntArray(2).also(::getLocationInWindow)
                fromBelow = e.y > at[1] - me[1] + scroll.height
            }
            MotionEvent.ACTION_MOVE -> {
                val up = startY - e.rawY
                val scroll = findViewById<View>(R.id.scroll)
                if (up > config.scaledTouchSlop && up > Math.abs(e.rawX - startX) && (fromBelow || !scroll.canScrollVertically(1))) {
                    // 글을 스크롤하다 넘어왔으면 여기서부터, 아니면 처음 닿은 곳부터 민 거리로 친다.
                    if (scroll.scrollY != startScroll) startY = e.rawY
                    return true
                }
            }
        }
        return false
    }

    /**
     * 글을 스크롤하는 동안에도 손짓을 계속 지켜본다.
     * 끝까지 스크롤한 뒤 계속 밀면 손을 떼지 않아도 카드가 닫힌다.
     */
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) = Unit

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val moving = getChildAt(0)
        // 휴대폰이 바쁘면 중간 신호 없이 손을 뗀 신호만 올 수 있어서, 뗄 때도 거리를 다시 잰다.
        if (e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_UP) {
            val dy = (e.rawY - startY).coerceAtMost(0f)
            moving.translationY = dy
            moving.alpha = 1f + dy / height
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val fast = tracker.run { computeCurrentVelocity(1000); yVelocity } < -config.scaledMinimumFlingVelocity * 8
                val far = moving.translationY < -height / 5f
                if (e.actionMasked == MotionEvent.ACTION_UP && moving.translationY < 0 && (fast || far)) {
                    moving.animate().translationY(-height.toFloat()).alpha(0f).setDuration(140).withEndAction { onClose() }
                } else {
                    moving.animate().translationY(0f).alpha(1f).setDuration(140)
                }
            }
        }
        return true
    }

    fun reset() {
        getChildAt(0).apply {
            animate().cancel()
            translationY = 0f
            alpha = 1f
        }
    }
}
