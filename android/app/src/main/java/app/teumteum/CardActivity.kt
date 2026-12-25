package app.teumteum

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 화면을 켜면 나오는 팁 카드. 위로 밀거나 아래 글자를 누르면 닫힌다. */
class CardActivity : Activity() {
    private lateinit var prefs: Prefs
    private var tip: Tip? = null

    /** 이번 카드를 사용자가 실제로 봤는지. 켜진 화면에서 카드가 맨 앞에 온 적이 있으면 참이다. */
    private var seen = false

    /** 카드가 떠 있는 동안 알람이나 전화벨이 울리기 시작하면 자리를 비켜 준다. */
    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            if (ScreenService.busy(this@CardActivity)) close()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        current = WeakReference(this)
        prefs = Prefs(this)
        setContentView(R.layout.card)
        padForSystemBars(findViewById(R.id.content))
        findViewById<SwipeLayout>(R.id.root).onClose = ::close
        findViewById<View>(R.id.close).setOnClickListener { close() }
        findViewById<View>(R.id.next).setOnClickListener { showNext() }
        findViewById<View>(R.id.open).setOnClickListener { openSource() }
        findViewById<TextView>(R.id.save).setOnClickListener {
            tip?.let { t -> prefs.toggleSaved(t.id) }
            drawSaved()
        }
        val kept = state?.getString("id")?.let { id -> Tips.load(this).tips.find { it.id == id } }
        if (kept != null) show(kept) else showNext()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        findViewById<SwipeLayout>(R.id.root).reset()
        if (seen) showNext() // 아직 못 본 카드라면 같은 팁을 그대로 보여 준다
    }

    override fun onStart() {
        super.onStart()
        // 휴대폰 언어가 영어여도 요일을 한글로 보여 준다.
        findViewById<TextView>(R.id.date).text = SimpleDateFormat("M월 d일 EEEE", Locale.KOREAN).format(Date())
        getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(playback, null)
        // 꺼진 화면에 미리 준비해 둔 사이 전화가 왔다면 방해하지 않고 사라진다.
        if (ScreenService.busy(this)) close()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isScreenOn()) seen = true
    }

    override fun onStop() {
        super.onStop()
        getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(playback)
        // 막 켜지는 중이라 아직 못 본 카드라면 그대로 둔다.
        if (isChangingConfigurations || !seen) return
        // 본 카드가 켜진 화면에서 가려졌다면 홈이나 다른 앱으로 간 것이다.
        // 화면이 꺼졌을 때는, 매번 보기라면 다음 팁으로 바뀔 테니 두고 간격을 둔 경우에는 닫는다.
        if (isScreenOn() || prefs.intervalMinutes > 0) close()
    }

    private fun isScreenOn() = getSystemService(PowerManager::class.java).isInteractive

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("id", tip?.id)
    }

    private fun showNext() {
        val tips = Tips.load(this).tips.filter { prefs.toolOn(it.tool) }
        val next = Picker.pick(tips, prefs.shown) ?: return close()
        prefs.markShown(next.id)
        prefs.lastShownAt = System.currentTimeMillis()
        show(next)
    }

    internal fun show(next: Tip) {
        tip = next
        seen = hasWindowFocus() && isScreenOn()
        findViewById<TextView>(R.id.label).text = tipLabel(next)
        findViewById<TextView>(R.id.title).text = next.title.keepWords()
        findViewById<TextView>(R.id.body).text = next.body.keepWords()
        findViewById<View>(R.id.example_box).visibility = if (next.example.isEmpty()) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.example).text = next.example.keepWords()
        drawSummary(findViewById(R.id.root), next)
        findViewById<View>(R.id.scroll).scrollTo(0, 0)
        drawSaved()
        fillScreen()
    }

    /** 크기를 바꿀 글자 칸과 원래 크기. */
    private val sizes by lazy {
        listOf(R.id.title, R.id.body, R.id.example, R.id.summary)
            .map { id -> findViewById<TextView>(id).let { it to it.textSize } }
    }

    /** 글이 짧으면 글자를 키워 화면을 채운다. 스크롤이 생기지 않는 가장 큰 크기를 고르고, 원래 크기보다 줄이지는 않는다. */
    private fun fillScreen() {
        val scroll = findViewById<ViewGroup>(R.id.scroll)
        val inside = scroll.getChildAt(0)
        // 첫 그림을 그리기 직전에 크기를 정해야 글자가 커지는 모습이 보이지 않는다.
        scroll.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroll.viewTreeObserver.removeOnPreDrawListener(this)
                val width = View.MeasureSpec.makeMeasureSpec(scroll.width, View.MeasureSpec.EXACTLY)
                for (scale in SCALES) {
                    for ((view, size) in sizes) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
                    inside.measure(width, View.MeasureSpec.UNSPECIFIED)
                    if (inside.measuredHeight <= scroll.height) break
                }
                scroll.requestLayout()
                return false
            }
        })
        scroll.invalidate()
    }

    private fun drawSaved() {
        val on = tip?.id in prefs.saved
        findViewById<TextView>(R.id.save).setText(if (on) R.string.saved else R.string.save)
        findViewById<View>(R.id.save).isSelected = on
    }

    /** 잠겨 있으면 먼저 잠금을 풀게 한 다음 원문을 연다. */
    private fun openSource() {
        val url = tip?.url ?: return
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return openLink(url).also { close() }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                openLink(url)
                close()
            }
        })
    }

    private fun close() {
        if (isFinishing) return
        closedAt = SystemClock.elapsedRealtime()
        finishAndRemoveTask()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        private val SCALES = listOf(1.35f, 1.3f, 1.25f, 1.2f, 1.15f, 1.1f, 1.05f, 1f)
        private var current: WeakReference<CardActivity>? = null

        /** 준비해 두었거나 보이는 카드가 있는지. */
        val isAlive get() = current?.get()?.let { !it.isFinishing && !it.isDestroyed } == true

        internal fun forget() { current = null }

        /** 마지막으로 닫힌 때. 방금 닫은 카드를 다시 띄우지 않는 데 쓴다. */
        var closedAt = -60_000L
            internal set

        fun intent(context: Context): Intent = Intent(context, CardActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}

private val INSIDE_WORD = Regex("(?<=[가-힣])(?=\\S)|(?<=\\S)(?=[가-힣])|(?<=(?:^|\\s)/)(?=\\S)")

/** 한글은 단어 중간에서도 줄이 바뀐다. 글자 사이에 보이지 않는 연결 문자를 넣어 띄어쓰기에서만 바뀌게 한다. /clear 같은 명령의 빗금도 떨어지지 않는다. */
fun String.keepWords() = replace(INSIDE_WORD, "\u2060")

/** 카드와 목록이 함께 쓰는 원문 요약 칸을 채운다. */
fun drawSummary(root: View, tip: Tip) {
    root.findViewById<View>(R.id.summary_box).visibility = if (tip.summary.isEmpty()) View.GONE else View.VISIBLE
    root.findViewById<TextView>(R.id.summary).text = tip.summary.keepWords()
    root.findViewById<TextView>(R.id.source).text = root.context.getString(R.string.source, tip.sourceName, tip.dateLabel).keepWords()
}

fun Context.tipLabel(tip: Tip) = tip.toolName + "  " + getString(if (tip.isNew) R.string.kind_new else R.string.kind_howto)

fun Activity.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: android.content.ActivityNotFoundException) {
        Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
    }
}
