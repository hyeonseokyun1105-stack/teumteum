package app.teumteum

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.thread

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private val intervals = mapOf(R.id.every0 to 0, R.id.every10 to 10, R.id.every30 to 30, R.id.every60 to 60)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = Prefs(this)
        setContentView(R.layout.settings)
        padForSystemBars(findViewById(R.id.root))
        findViewById<View>(R.id.back).setOnClickListener { finish() }

        findViewById<CompoundButton>(R.id.enabled).apply {
            isChecked = prefs.enabled
            setOnCheckedChangeListener { _, on ->
                prefs.enabled = on
                ScreenService.refresh(this@SettingsActivity)
                if (on && !ScreenService.canShow(this@SettingsActivity)) askOverlay()
                draw()
            }
        }
        for ((id, minutes) in intervals) findViewById<View>(id).setOnClickListener {
            prefs.intervalMinutes = minutes
            draw()
        }
        tool(R.id.claude, "claude", R.id.codex)
        tool(R.id.codex, "codex", R.id.claude)
        findViewById<View>(R.id.overlay).setOnClickListener { askOverlay() }
        findViewById<View>(R.id.battery).setOnClickListener { askBattery() }
        findViewById<View>(R.id.preview).setOnClickListener { startActivity(CardActivity.intent(this)) }
        findViewById<View>(R.id.sync).setOnClickListener { sync() }
    }

    override fun onResume() {
        super.onResume()
        ScreenService.refresh(this)
        draw()
    }

    /** 둘 다 끄면 보여 줄 팁이 없으므로 마지막 하나는 끄지 못하게 한다. */
    private fun tool(id: Int, name: String, otherId: Int) = findViewById<CompoundButton>(id).run {
        isChecked = prefs.toolOn(name)
        setOnCheckedChangeListener { _, on ->
            prefs.setTool(name, on)
            val other = this@SettingsActivity.findViewById<CompoundButton>(otherId)
            if (!on && !other.isChecked) other.isChecked = true
        }
    }

    private fun sync() {
        val status = findViewById<TextView>(R.id.sync_status)
        findViewById<View>(R.id.sync).isEnabled = false
        status.setText(R.string.syncing)
        thread {
            val result = Sync.run(applicationContext)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                findViewById<View>(R.id.sync).isEnabled = true
                draw()
                when (result) {
                    Sync.Result.UPDATED -> status.setText(R.string.sync_updated)
                    Sync.Result.SAME -> status.setText(R.string.sync_same)
                    Sync.Result.FAILED -> status.setText(R.string.sync_failed)
                }
            }
        }
    }

    private fun draw() {
        for ((id, minutes) in intervals) findViewById<View>(id).isSelected = minutes == prefs.intervalMinutes
        state(R.id.overlay_status, ScreenService.canShow(this))
        state(R.id.battery_status, batteryFree())
        val file = Tips.load(this)
        val day = runCatching { Instant.parse(file.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
        findViewById<TextView>(R.id.sync_status).text =
            if (day == null) "" else getString(R.string.sync_date, day.monthValue, day.dayOfMonth, file.tips.size)
    }

    private fun state(id: Int, ok: Boolean) = findViewById<TextView>(id).run {
        setText(if (ok) R.string.allowed else R.string.needed)
        isSelected = !ok
    }
}
