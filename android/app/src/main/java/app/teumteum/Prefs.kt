package app.teumteum

import android.content.Context
import android.content.SharedPreferences

/** 설정과 기록을 휴대폰 안에만 저장한다. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = p.getBoolean("enabled", true)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    /** 카드를 다시 띄우기까지 쉬는 시간(분). 0이면 켤 때마다. */
    var intervalMinutes: Int
        get() = p.getInt("interval", 0)
        set(v) = p.edit().putInt("interval", v).apply()

    var lastShownAt: Long
        get() = p.getLong("lastShownAt", 0)
        set(v) = p.edit().putLong("lastShownAt", v).apply()

    var lastSyncAt: Long
        get() = p.getLong("lastSyncAt", 0)
        set(v) = p.edit().putLong("lastSyncAt", v).apply()

    var etag: String?
        get() = p.getString("etag", null)
        set(v) = p.edit().putString("etag", v).apply()

    var batteryAsked: Boolean
        get() = p.getBoolean("batteryAsked", false)
        set(v) = p.edit().putBoolean("batteryAsked", v).apply()

    fun toolOn(tool: String) = p.getBoolean("tool_$tool", true)
    fun setTool(tool: String, on: Boolean) = p.edit().putBoolean("tool_$tool", on).apply()

    val saved: Set<String> get() = p.getStringSet("saved", emptySet())!!
    fun toggleSaved(id: String): Boolean {
        val now = id !in saved
        p.edit().putStringSet("saved", if (now) saved + id else saved - id).apply()
        return now
    }

    val shown: List<String> get() = p.getString("shown", "")!!.split('\n').filter { it.isNotEmpty() }
    fun markShown(id: String) =
        p.edit().putString("shown", (shown - id + id).takeLast(300).joinToString("\n")).apply()

    /** 지난번에 띄운 뒤로 정한 시간이 지났는지. 시계를 뒤로 돌린 경우에도 막히지 않게 한다. */
    fun isDue(now: Long): Boolean {
        val passed = now - lastShownAt
        return intervalMinutes == 0 || passed < 0 || passed >= intervalMinutes * 60_000L
    }
}
