package app.teumteum

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import kotlin.concurrent.thread

/** 모아 둔 팁을 훑어보는 첫 화면. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private var filter = R.id.all
    private var openId: String? = null
    private var rows: List<Tip> = emptyList()
    private val adapter = Rows()
    private val filters = listOf(R.id.all, R.id.howto, R.id.news, R.id.bookmarks)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        filter = state?.getInt("filter") ?: R.id.all
        openId = state?.getString("open")
        setContentView(R.layout.main)
        padForSystemBars(findViewById(R.id.root))
        findViewById<View>(R.id.settings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<View>(R.id.allow).setOnClickListener {
            if (!ScreenService.canShow(this)) askOverlay() else {
                prefs.batteryAsked = true
                askBattery()
            }
        }
        for (id in filters) findViewById<View>(id).setOnClickListener {
            filter = id
            openId = null
            refresh()
            findViewById<ListView>(R.id.list).setSelection(0)
        }
        findViewById<ListView>(R.id.list).apply {
            adapter = this@MainActivity.adapter
            emptyView = this@MainActivity.findViewById(R.id.empty)
            setOnItemClickListener { _, _, position, _ ->
                openId = rows[position].id.takeIf { it != openId }
                this@MainActivity.adapter.notifyDataSetChanged()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenService.refresh(this)
        refresh()
        if (System.currentTimeMillis() - prefs.lastSyncAt > SYNC_AFTER) thread {
            if (Sync.run(applicationContext) == Sync.Result.UPDATED) runOnUiThread { if (!isDestroyed) refresh() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("filter", filter)
        out.putString("open", openId)
    }

    private fun refresh() {
        val saved = prefs.saved
        rows = Tips.load(this).tips.filter {
            when (filter) {
                R.id.howto -> !it.isNew && prefs.toolOn(it.tool)
                R.id.news -> it.isNew && prefs.toolOn(it.tool)
                R.id.bookmarks -> it.id in saved
                else -> prefs.toolOn(it.tool)
            }
        }.sortedWith(compareByDescending<Tip> { it.isNew }.thenByDescending { it.date })
        adapter.notifyDataSetChanged()
        for (id in filters) findViewById<View>(id).isSelected = id == filter
        drawSetup()
        findViewById<TextView>(R.id.empty).setText(if (filter == R.id.bookmarks) R.string.empty_saved else R.string.empty)
    }

    /** 처음 쓸 때 필요한 두 가지를 하나씩 차례로 안내한다. */
    private fun drawSetup() {
        val overlay = ScreenService.canShow(this)
        val done = overlay && (prefs.batteryAsked || batteryFree())
        findViewById<View>(R.id.setup).visibility = if (done) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.setup_title).setText(if (overlay) R.string.battery_title else R.string.setup_title)
        findViewById<TextView>(R.id.setup_body).text = getString(if (overlay) R.string.battery_body else R.string.setup_body).keepWords()
        findViewById<TextView>(R.id.allow).setText(if (overlay) R.string.battery else R.string.allow)
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = rows[i].id.hashCode().toLong()

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val view = old ?: layoutInflater.inflate(R.layout.row, parent, false)
            val tip = rows[i]
            val open = tip.id == openId
            view.findViewById<TextView>(R.id.label).text = tipLabel(tip)
            view.findViewById<TextView>(R.id.date).text = tip.dateLabel
            view.findViewById<TextView>(R.id.title).text = tip.title.keepWords()
            view.findViewById<View>(R.id.detail).visibility = if (open) View.VISIBLE else View.GONE
            if (open) {
                view.findViewById<TextView>(R.id.body).text = tip.body.keepWords()
                view.findViewById<TextView>(R.id.example).text = tip.example.keepWords()
                view.findViewById<View>(R.id.example_box).visibility = if (tip.example.isEmpty()) View.GONE else View.VISIBLE
                drawSummary(view, tip)
                val save = view.findViewById<TextView>(R.id.save)
                fun draw() {
                    val on = tip.id in prefs.saved
                    save.isSelected = on
                    save.setText(if (on) R.string.saved else R.string.save)
                }
                draw()
                save.setOnClickListener { prefs.toggleSaved(tip.id); draw() }
                view.findViewById<View>(R.id.open).setOnClickListener { openLink(tip.url) }
            }
            return view
        }
    }

    private companion object { const val SYNC_AFTER = 6 * 60 * 60 * 1000L }
}

/** '다른 앱 위에 표시' 권한 화면을 연다. */
fun Activity.askOverlay() {
    val app = Uri.parse("package:$packageName")
    runCatching { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)) }
        .onFailure { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) }
}

fun Activity.batteryFree() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/** 절전 기능이 화면 감지를 멈추지 않게 예외로 등록해 달라고 묻는다. 이미 풀렸다면 목록을 연다. */
@SuppressLint("BatteryLife")
fun Activity.askBattery() {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
    val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    runCatching { startActivity(if (batteryFree()) list else ask) }.onFailure { runCatching { startActivity(list) } }
}

/** 상태 표시줄과 아래 막대에 글자가 가리지 않도록 여백을 더한다. */
fun Activity.padForSystemBars(view: View) {
    val (l, t, r, b) = listOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
    if (Build.VERSION.SDK_INT >= 30) {
        window.setDecorFitsSystemWindows(false)
        view.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom)
            insets
        }
    }
}
