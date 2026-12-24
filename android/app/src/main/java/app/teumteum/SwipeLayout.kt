package app.teumteum

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout

/** 위로 미는 손짓을 따라 움직이다가 충분히 밀면 닫는다. 글이 길어 스크롤이 남았으면 스크롤이 먼저다. */
class SwipeLayout(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    var onClose: () -> Unit = {}
    private val config = ViewConfiguration.get(context)
    private var startX = 0f
    private var startY = 0f
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.rawX
                startY = e.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val up = startY - e.rawY
                val scroll = findViewById<View>(R.id.scroll)
                if (up > config.scaledTouchSlop && up > Math.abs(e.rawX - startX) && !scroll.canScrollVertically(1)) {
                    startY = e.rawY
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val moving = getChildAt(0)
        val track = tracker ?: VelocityTracker.obtain().also { tracker = it }
        // 화면이 손가락을 따라 움직이므로 화면 기준 좌표로 속도를 잰다.
        val screen = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
        track.addMovement(screen)
        screen.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = (e.rawY - startY).coerceAtMost(0f)
                moving.translationY = dy
                moving.alpha = 1f + dy / height
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                track.computeCurrentVelocity(1000)
                val fast = track.yVelocity < -config.scaledMinimumFlingVelocity * 8
                val far = moving.translationY < -height / 5f
                tracker?.recycle()
                tracker = null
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
