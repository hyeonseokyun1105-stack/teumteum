package app.teumteum

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import android.widget.Toast

/** 화면을 켜면 나오는 팁 카드. 위로 밀거나 아래 글자를 누르면 닫힌다. */
class CardActivity : Activity() {
    private lateinit var prefs: Prefs
    private var tip: Tip? = null

    /** 이번 카드를 사용자가 실제로 봤는지. 켜진 화면에서 카드가 맨 앞에 온 적이 있으면 참이다. */
    private var seen = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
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
        isVisible = true
        // 꺼진 화면에 미리 준비해 둔 사이 전화가 왔다면 방해하지 않고 사라진다.
        if (ScreenService.inCall(this)) close()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && isScreenOn()) seen = true
    }

    override fun onStop() {
        super.onStop()
        isVisible = false
        // 본 카드가 켜진 화면에서 가려졌다면 홈이나 다른 앱으로 간 것이다.
        // 화면이 꺼졌거나 막 켜지는 중이라 아직 못 본 카드라면 그대로 둔다.
        if (!isChangingConfigurations && seen && isScreenOn()) close()
    }

    private fun isScreenOn() = getSystemService(PowerManager::class.java).isInteractive

    override fun onDestroy() {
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

    private fun show(next: Tip) {
        tip = next
        seen = hasWindowFocus() && isScreenOn()
        findViewById<TextView>(R.id.label).text = tipLabel(next)
        findViewById<TextView>(R.id.title).text = next.title.keepWords()
        findViewById<TextView>(R.id.body).text = next.body.keepWords()
        findViewById<View>(R.id.example_box).visibility = if (next.example.isEmpty()) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.example).text = next.example.keepWords()
        findViewById<TextView>(R.id.source).text = getString(R.string.source, next.dateLabel)
        findViewById<View>(R.id.scroll).scrollTo(0, 0)
        drawSaved()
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
        /** 카드가 지금 화면에 나와 있는지. */
        var isVisible = false
            internal set

        /** 마지막으로 닫힌 때. 방금 닫은 카드를 다시 띄우지 않는 데 쓴다. */
        var closedAt = -60_000L
            internal set

        fun intent(context: Context): Intent = Intent(context, CardActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}

private val INSIDE_WORD = Regex("(?<=[가-힣])(?=\\S)|(?<=\\S)(?=[가-힣])")

/** 한글은 단어 중간에서도 줄이 바뀐다. 글자 사이에 보이지 않는 연결 문자를 넣어 띄어쓰기에서만 바뀌게 한다. */
fun String.keepWords() = replace(INSIDE_WORD, "\u2060")

fun Context.tipLabel(tip: Tip) = tip.toolName + "  " + getString(if (tip.isNew) R.string.kind_new else R.string.kind_howto)

fun Activity.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: android.content.ActivityNotFoundException) {
        Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
    }
}
