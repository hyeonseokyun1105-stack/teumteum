package app.teumteum

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioManager
import android.os.PowerManager
import android.view.MotionEvent
import android.view.View
import android.widget.ListView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "ko-w412dp-h915dp-420dpi")
class AppTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var prefs: Prefs

    @Before fun setUp() {
        Tips.forget()
        CardActivity.forget()
        CardActivity.closedAt = -60_000L
        prefs = Prefs(app)
        ShadowSettings.setCanDrawOverlays(true)
    }

    private fun tip(id: String, new: Boolean = false, date: String = "2026-12-01") =
        Tip(id, "claude", new, "t", "b", "", "https://github.com/a", date)

    private fun shot(activity: android.app.Activity, name: String) {
        val dir = System.getProperty("shots").orEmpty().ifEmpty { return }
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val v = activity.window.decorView
        v.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bitmap))
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun card() = Robolectric.buildActivity(CardActivity::class.java).setup()
    private fun CardActivity.text(id: Int) = findViewById<TextView>(id).text.toString()

    // 팁 고르기
    @Test fun `안 본 팁을 모두 보여 준 뒤에야 반복한다`() {
        val tips = (1..20).map { tip("$it", it % 4 == 0) }
        val shown = mutableListOf<String>()
        repeat(20) { shown += Picker.pick(tips, shown, Random(it))!!.id }
        assertEquals(20, shown.toSet().size)
        val again = Picker.pick(tips, shown)!!.id
        assertTrue(again in shown.take(6))
    }

    @Test fun `새 소식은 최신부터 나오고 연달아 나오지 않는다`() {
        val tips = listOf(tip("old", true, "2026-11-01"), tip("new", true, "2026-12-20"), tip("how"))
        assertEquals("new", Picker.pick(tips, emptyList())!!.id)
        assertEquals("how", Picker.pick(tips, listOf("new"))!!.id)
        assertNull(Picker.pick(emptyList(), emptyList()))
    }

    @Test fun `같은 원문에서 나온 팁은 가까이 붙여 보여 주지 않는다`() {
        val tips = listOf("a", "a", "a", "b", "c").mapIndexed { i, page -> tip("$i").copy(url = "https://github.com/$page") }
        repeat(30) { seed ->
            val shown = mutableListOf("0")
            repeat(2) { shown += Picker.pick(tips, shown, Random(seed))!!.id }
            assertEquals(setOf("0", "3", "4"), shown.toSet())
        }
        assertNotNull(Picker.pick(tips.take(3), listOf("0")))
    }

    @Test fun `모든 팁에 원문 요약과 출처 이름이 있다`() {
        for (t in Tips.load(app).tips) {
            assertTrue(t.title, t.summary.length >= 40)
            assertTrue(t.sourceName, t.sourceName.contains("공식 문서") || t.sourceName.contains("변경 기록"))
        }
        val a = showTip("seed-33")
        assertEquals("Claude Code 변경 기록 v2.1.354, 12월 21일 발표", a.text(R.id.source).replace("\u2060", ""))
        assertTrue(a.text(R.id.summary).isNotEmpty())
    }

    // 저장과 읽기
    @Test fun `기본 팁이 들어 있고 깨진 파일은 무시한다`() {
        assertTrue(Tips.load(app).tips.size >= 30)
        File(app.filesDir, "tips.json").writeText("{깨진 파일")
        Tips.forget()
        assertTrue(Tips.load(app).tips.size >= 30)
    }

    @Test fun `공식 주소가 아닌 팁은 버린다`() {
        val good = """{"id":"a","tool":"claude","kind":"new","title":"t","body":"b","url":"https://github.com/x","date":"2026-12-01"}"""
        val file = """{"updatedAt":"x","tips":[$good,${good.replace("https://", "http://").replace("\"a\"", "\"b\"")},{"id":1}]}"""
        assertEquals(listOf("a"), Tips.parse(file).tips.map { it.id })
        assertThrows(Exception::class.java) { Tips.parse("""{"updatedAt":"x","tips":[]}""") }
    }

    @Test fun `간격 설정을 지킨다`() {
        assertTrue(prefs.isDue(1000))
        prefs.intervalMinutes = 10
        prefs.lastShownAt = 1_000_000
        assertFalse(prefs.isDue(1_000_000 + 9 * 60_000))
        assertTrue(prefs.isDue(1_000_000 + 10 * 60_000))
        assertTrue(prefs.isDue(5))
    }

    // 내려받기
    private fun serve(vararg replies: String, block: (String) -> Unit) = ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
        thread(isDaemon = true) {
            for (reply in replies) server.accept().use { s ->
                val reader = s.getInputStream().bufferedReader()
                while (reader.readLine().orEmpty().isNotEmpty()) Unit
                s.getOutputStream().write(reply.toByteArray())
            }
        }
        block("http://127.0.0.1:${server.localPort}/")
    }

    private fun ok(body: String) = "HTTP/1.1 200 OK\r\nETag: \"1\"\r\nConnection: close\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body"

    @Test fun `새 팁을 받고 잘못된 응답에는 기존 팁을 지킨다`() {
        val fresh = """{"updatedAt":"2099-01-01T00:00:00Z","tips":[{"id":"z","tool":"codex","kind":"new","title":"새것","body":"b","url":"https://github.com/x","date":"2026-12-24"}]}"""
        serve(ok(fresh), "HTTP/1.1 304 Not Modified\r\nConnection: close\r\n\r\n", ok("<html>"), "HTTP/1.1 500 x\r\nConnection: close\r\nContent-Length: 0\r\n\r\n") { url ->
            assertEquals(Sync.Result.UPDATED, Sync.run(app, url))
            assertEquals("새것", Tips.load(app).tips.single().title)
            assertEquals(Sync.Result.SAME, Sync.run(app, url))
            assertEquals(Sync.Result.FAILED, Sync.run(app, url))
            assertEquals(Sync.Result.FAILED, Sync.run(app, url))
            assertEquals("새것", Tips.load(app).tips.single().title)
        }
        assertEquals(Sync.Result.FAILED, Sync.run(app, "http://127.0.0.1:1/"))
    }

    // 화면이 꺼지고 켜질 때
    private fun started() = shadowOf(app).run { var last: Intent? = null; while (true) last = nextStartedActivity ?: break; last }
    /** 화면을 실제로 끄거나 켠 다음 신호를 보낸다. 켜기는 꺼져 있던 화면에서 시작한다. */
    private fun send(action: String) {
        val on = action == Intent.ACTION_SCREEN_ON
        if (on && awake()) screen(false)
        screen(on)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
    }

    private fun awake() = app.getSystemService(PowerManager::class.java).isInteractive
    private fun screen(on: Boolean) {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
        late(if (on) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)
    }
    private fun late(action: String) {
        app.sendBroadcast(Intent(action))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
    }

    @Test fun `화면이 꺼지면 카드를 준비하고 조건이 안 맞으면 띄우지 않는다`() {
        Robolectric.buildService(ScreenService::class.java).create()
        send(Intent.ACTION_SCREEN_OFF)
        assertEquals(CardActivity::class.java.name, started()?.component?.className)

        prefs.intervalMinutes = 30
        prefs.lastShownAt = System.currentTimeMillis()
        send(Intent.ACTION_SCREEN_OFF); send(Intent.ACTION_SCREEN_ON)
        assertNull(started())
        prefs.lastShownAt = 0
        send(Intent.ACTION_SCREEN_ON)
        assertNotNull(started())

        prefs.intervalMinutes = 0
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        send(Intent.ACTION_SCREEN_OFF)
        assertNull(started())
        app.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        ShadowSettings.setCanDrawOverlays(false)
        send(Intent.ACTION_SCREEN_OFF)
        assertNull(started())
        ShadowSettings.setCanDrawOverlays(true)
        prefs.enabled = false
        send(Intent.ACTION_SCREEN_OFF)
        assertNull(started())
    }

    @Test fun `화면 상태만 바뀌어도 카드를 준비하고 뒤늦은 신호에는 다시 띄우지 않는다`() {
        Robolectric.buildService(ScreenService::class.java).create()
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        val main = shadowOf(android.os.Looper.getMainLooper())
        fun changed() { // 방송 없이 화면이 바뀌었다는 알림만 보낸다
            val id = android.view.Display.DEFAULT_DISPLAY
            org.robolectric.shadows.ShadowDisplayManager.changeDisplay(id, if (awake()) "w412dp-h915dp" else "w412dp-h914dp")
            main.idleFor(java.time.Duration.ofMillis(400))
        }
        power.turnScreenOn(false); changed()
        assertNotNull(started())
        power.turnScreenOn(true); changed()
        started()
        // 늦게 도착한 꺼짐, 켜짐
        late(Intent.ACTION_SCREEN_OFF); late(Intent.ACTION_SCREEN_ON)
        assertNull(started())
        // 바뀐 것을 통째로 놓쳤어도 켜짐 신호가 오면 띄운다
        main.idleFor(java.time.Duration.ofSeconds(20))
        late(Intent.ACTION_SCREEN_ON)
        assertNotNull(started())
    }

    @Test fun `준비된 카드가 다른 화면에 덮여 있으면 끼어들지 않는다`() {
        Robolectric.buildService(ScreenService::class.java).create()
        val c = Robolectric.buildActivity(CardActivity::class.java).create()
        screen(false)
        started()
        send(Intent.ACTION_SCREEN_ON)
        assertNull(started())
        c.destroy()
        send(Intent.ACTION_SCREEN_ON)
        assertNotNull(started())
    }

    private fun sound(usage: Int?) = shadowOf(app.getSystemService(AudioManager::class.java)).setActivePlaybackConfigurationsFor(
        listOfNotNull(usage).map { android.media.AudioAttributes.Builder().setUsage(it).build() }, true)

    @Test fun `알람이 울리면 띄우지 않고 떠 있던 카드는 비켜 준다`() {
        Robolectric.buildService(ScreenService::class.java).create()
        sound(android.media.AudioAttributes.USAGE_ALARM)
        send(Intent.ACTION_SCREEN_OFF)
        assertNull(started())
        sound(android.media.AudioAttributes.USAGE_MEDIA)
        val a = card().get()
        assertFalse(a.isFinishing)
        sound(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(a.isFinishing)
        sound(null)
    }

    @Test fun `간격을 둔 경우 화면을 끄면 보던 카드는 닫힌다`() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        prefs.intervalMinutes = 30
        val a = card().windowFocusChanged(true)
        power.turnScreenOn(false)
        a.pause().stop()
        assertTrue(a.get().isFinishing)
        power.turnScreenOn(true)
    }

    @Test fun `두 달 넘은 소식은 빠지고 요령은 남는다`() {
        val tips = listOf(tip("old", true, "2026-10-01"), tip("new", true, "2026-12-01"), tip("how", false, "2020-01-01"))
        assertEquals(listOf("new", "how"), Tips.current(tips, java.time.LocalDate.of(2026, 12, 25)).map { it.id })
        assertEquals(1, Tips.current(listOf(tip("old", true, "2020-01-01"))).size)
    }

    // 카드
    @Test fun `카드는 버튼으로 넘기고 저장하고 닫는다`() {
        val c = card()
        val a = c.get()
        val first = a.text(R.id.title)
        a.findViewById<View>(R.id.save).performClick()
        assertEquals(1, prefs.saved.size)
        assertEquals("저장됨", a.text(R.id.save))
        a.findViewById<View>(R.id.next).performClick()
        assertNotEquals(first, a.text(R.id.title))
        assertEquals("저장", a.text(R.id.save))
        a.findViewById<View>(R.id.close).performClick()
        assertTrue(a.isFinishing)
        c.pause().stop().destroy()
        assertFalse(CardActivity.isAlive)
        // 방금 닫았으면 뒤늦게 온 켜짐 신호가 카드를 다시 부르지 않는다
        Robolectric.buildService(ScreenService::class.java).create()
        screen(false)
        started()
        send(Intent.ACTION_SCREEN_ON)
        assertNull(started())
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4))
        send(Intent.ACTION_SCREEN_ON)
        assertNotNull(started())
    }

    @Test fun `화면이 꺼지면 남고 다른 앱에 가려지면 닫힌다`() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        val a = card().windowFocusChanged(true)
        power.turnScreenOn(false)
        a.pause().stop()
        assertFalse(a.get().isFinishing)
        power.turnScreenOn(true)
        a.restart().start().resume().pause().stop()
        assertTrue(a.get().isFinishing)
    }

    @Test fun `켜지는 도중 가려진 카드는 닫히지 않고 같은 팁을 지킨다`() {
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        power.turnScreenOn(false)
        val a = Robolectric.buildActivity(CardActivity::class.java).create().start().resume().visible()
        val title = a.get().text(R.id.title)
        power.turnScreenOn(true)
        a.pause().stop()
        assertFalse(a.get().isFinishing)
        a.newIntent(Intent())
        assertEquals(title, a.get().text(R.id.title))
        a.restart().start().resume().windowFocusChanged(true).pause().stop()
        assertTrue(a.get().isFinishing)
    }

    @Test fun `화면을 돌려도 같은 팁이 남는다`() {
        val c = card()
        val title = c.get().text(R.id.title)
        c.recreate()
        assertEquals(title, c.get().text(R.id.title))
    }

    private fun swipe(a: CardActivity, dy: Float, steps: Int = 10, start: Float = 0.6f) {
        val root = a.findViewById<View>(R.id.root)
        val x = root.width / 2f
        val from = root.height * start
        var t = 0L
        fun send(action: Int, y: Float) = MotionEvent.obtain(0, t, action, x, y, 0).also { root.dispatchTouchEvent(it); it.recycle(); t += 16 }
        send(MotionEvent.ACTION_DOWN, from)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, from + dy * i / steps)
        send(MotionEvent.ACTION_UP, from + dy)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
    }

    @Test fun `위로 밀면 닫히고 살짝 밀거나 아래로 밀면 그대로다`() {
        val a = card().get()
        swipe(a, 600f)
        assertFalse(a.isFinishing)
        swipe(a, -900f)
        assertTrue(a.isFinishing)
    }

    @Test fun `화면 신호를 다른 앱보다 먼저 받는다`() {
        Robolectric.buildService(ScreenService::class.java).create()
        val ours = shadowOf(app).registeredReceivers.map { it.intentFilter }.filter { it.hasAction(android.content.Intent.ACTION_SCREEN_OFF) }
        assertEquals(listOf(999), ours.map { it.priority })
    }

    @Test fun `휴대폰이 느려서 움직임이 한 번만 전달돼도 닫힌다`() {
        val a = card().get()
        swipe(a, -900f, steps = 1)
        assertTrue(a.isFinishing)
    }

    @Test @Config(qualifiers = "w320dp-h560dp-mdpi") fun `글이 넘치면 글부터 넘기고 아래쪽에서 밀면 바로 닫힌다`() {
        val a = showTip("seed-01")
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(a.findViewById<View>(R.id.scroll).canScrollVertically(1))
        val height = a.findViewById<View>(R.id.root).height
        swipe(a, -height * 0.2f)
        assertFalse(a.isFinishing)
        assertTrue(a.findViewById<View>(R.id.scroll).scrollY > 0)
        a.findViewById<View>(R.id.scroll).scrollTo(0, 0)
        swipe(a, -height * 0.5f, start = 0.95f)
        assertTrue("밀린 거리 ${(a.findViewById<View>(R.id.root) as SwipeLayout).getChildAt(0).translationY}, " +
            "스크롤 남음 ${a.findViewById<View>(R.id.scroll).canScrollVertically(1)}", a.isFinishing)
    }

    /** 갤럭시에서 가장 흔한 크기(360x780)에서 상태 표시줄 자리를 뺀 화면에 모든 팁이 스크롤 없이 들어가야 한다. */
    @Test @Config(qualifiers = "w360dp-h720dp-420dpi") fun `흔한 갤럭시 화면에 모든 팁이 한눈에 들어온다`() {
        val c = card()
        val scroll = c.get().findViewById<android.widget.ScrollView>(R.id.scroll)
        val sizes = mutableSetOf<Float>()
        val over = Tips.load(app).tips.mapNotNull { t ->
            c.get().show(t)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            sizes += c.get().findViewById<TextView>(R.id.body).textSize / 2.625f
            val more = scroll.getChildAt(0).height - scroll.height
            if (more > 0) "${t.title} ${(more / 2.625).toInt()}dp" else null
        }
        assertEquals(emptyList<String>(), over)
        assertTrue("글자 크기 $sizes", sizes.min() >= 15.9f && sizes.max() > 18f)
    }

    // 첫 화면과 설정
    @Test fun `목록을 거르고 펼친다`() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val list = a.findViewById<ListView>(R.id.list)
        assertEquals(Tips.load(app).tips.size, list.count)
        a.findViewById<View>(R.id.news).performClick()
        assertEquals(Tips.load(app).tips.count { it.isNew }, list.count)
        a.findViewById<View>(R.id.bookmarks).performClick()
        assertEquals(0, list.count)
        a.findViewById<View>(R.id.all).performClick()
        list.performItemClick(null, 0, 0)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, list.getChildAt(0).findViewById<View>(R.id.detail).visibility)
        shot(a, "main_light")
    }

    @Test fun `팁 파일에 있는 도구마다 스위치가 생기고 모두 끌 수는 없다`() {
        val a = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val box = a.findViewById<android.view.ViewGroup>(R.id.tool_box)
        val rows = (0 until box.childCount).map { box.getChildAt(it) as android.widget.CompoundButton }
        assertEquals(listOf("Claude Code", "Codex", "OpenCode", "Gemini CLI", "Copilot CLI"), rows.map { it.text.toString() })
        shot(a, "settings_light")
        rows.forEach { it.performClick() }
        assertEquals(listOf(false, false, false, false, true), rows.map { it.isChecked })
        assertTrue(prefs.toolOn("copilot"))
        assertFalse(prefs.toolOn("claude"))
        a.findViewById<View>(R.id.every30).performClick()
        assertEquals(30, prefs.intervalMinutes)
    }

    @Test fun `도구 이름은 팁 파일에서 오고 예전 파일도 읽힌다`() {
        fun file(tool: String, names: String) = Tips.parse("""{"updatedAt":"x",$names"tips":[{"id":"a","tool":"$tool","kind":"new","title":"t","body":"b","url":"https://example.com/releases/tag/v1","date":"2026-12-24"}]}""")
        assertEquals("새 도구 변경 기록 v1", file("later", """"tools":{"later":"새 도구","unused":"안 씀"},""").tips[0].sourceName)
        assertEquals(mapOf("later" to "새 도구"), file("later", """"tools":{"later":"새 도구","unused":"안 씀"},""").tools)
        assertEquals("Codex", file("codex", "").tips[0].toolName)
    }

    // 화면 그림
    private fun showTip(id: String): CardActivity {
        val b = android.os.Bundle().apply { putString("id", id) }
        return Robolectric.buildActivity(CardActivity::class.java).create(b).start().resume().visible().get()
    }

    @Test fun shotCardHarness() = shot(showTip(Tips.load(app).tips.first { it.tool == "opencode" && !it.isNew }.id), "card_opencode")
    @Test fun shotCard() = shot(showTip("seed-01"), "card_light")
    @Test fun shotCardPlain() = shot(showTip("seed-38"), "card_plain")
    @Test @Config(qualifiers = "w360dp-h780dp-420dpi") fun shotCardGalaxy() = shot(showTip("seed-20"), "card_360")
    @Test @Config(qualifiers = "+night") fun shotCardNight() = shot(showTip("seed-33"), "card_dark")
    @Test fun `명령어의 빗금은 줄 끝에 혼자 남지 않는다`() = assertEquals("a /\u2060clear b/c", "a /clear b/c".keepWords())
    @Test fun `줄은 띄어쓰기에서만 바뀐다`() {
        val v = showTip("seed-01").findViewById<TextView>(R.id.body)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        for (i in 0 until v.layout.lineCount - 1) assertEquals(' ', v.text[v.layout.getLineEnd(i) - 1])
    }
    @Test fun shotBattery() = shot(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "main_battery")
    @Test @Config(qualifiers = "+night") fun shotMainNight() {
        ShadowSettings.setCanDrawOverlays(false)
        shot(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "main_dark_setup")
    }

    /** 가장 작은 화면과 가장 큰 글자에서도 버튼이 화면 안에 남아야 한다. */
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi", fontScale = 1.6f) fun smallScreenLargeFont() {
        val a = showTip("seed-01")
        shadowOf(android.os.Looper.getMainLooper()).idle()
        shot(a, "card_small")
        val close = a.findViewById<View>(R.id.close)
        val at = IntArray(2).also(close::getLocationInWindow)
        assertTrue(at[1] + close.height <= a.window.decorView.height)
        assertTrue(a.findViewById<View>(R.id.scroll).height > 0)
    }
}
