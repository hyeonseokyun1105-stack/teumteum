package app.teumteum

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.time.LocalDate

data class Tip(
    val id: String, val tool: String, val isNew: Boolean,
    val title: String, val body: String, val example: String,
    val url: String, val date: String, val summary: String = "", val toolName: String = tool,
) {
    /** 어느 공식 자료인지. 예: Claude Code 변경 기록 v2.1.354 */
    val sourceName: String get() = when {
        "/releases/tag/" in url -> "$toolName 변경 기록 " + url.substringAfterLast('/')
        "/changelog" in url -> "$toolName 변경 기록"
        else -> "$toolName 공식 문서"
    }

    /** 2026-12-21 -> 12월 21일. 새 소식은 발표한 날, 요령은 문서를 확인한 날이다. */
    val dateLabel: String get() {
        val (_, month, day) = date.split("-").map(String::toInt)
        return "${month}월 ${day}일 " + if (isNew) "발표" else "확인"
    }
}

/** [tools]는 도구의 짧은 이름과 화면에 보일 이름. 팁 파일이 정하므로 도구가 늘어도 앱은 그대로 쓴다. */
data class TipFile(val updatedAt: String, val tips: List<Tip>, val tools: Map<String, String> = emptyMap())

/** 팁 목록을 읽고 저장한다. 내려받은 파일이 없거나 깨졌으면 앱에 들어 있는 기본 팁을 쓴다. */
object Tips {
    /** 도구 이름이 없던 예전 팁 파일에 쓴다. */
    private val OLD_NAMES = mapOf("claude" to "Claude Code", "codex" to "Codex")
    @Volatile private var cached: TipFile? = null

    private fun file(context: Context) = AtomicFile(File(context.filesDir, "tips.json"))

    fun load(context: Context): TipFile = cached ?: synchronized(this) {
        cached ?: run {
            val bundled = parse(context.assets.open("tips.json").bufferedReader().use { it.readText() })
            val saved = runCatching { parse(String(file(context).readFully())) }.getOrNull()
            // 앱을 업데이트해서 기본 팁이 더 최신일 수도 있다.
            val newest = if (saved != null && saved.updatedAt >= bundled.updatedAt) saved else bundled
            newest.copy(tips = current(newest.tips)).also { cached = it }
        }
    }

    /** 내려받은 내용이 정상일 때만 저장한다. */
    fun save(context: Context, text: String) {
        parse(text)
        synchronized(this) {
            val target = file(context)
            val out = target.startWrite()
            try {
                out.write(text.toByteArray())
                target.finishWrite(out)
            } catch (e: Exception) {
                target.failWrite(out)
                throw e
            }
            cached = null
        }
    }

    /** 발표한 지 60일이 넘은 소식은 더 이상 새 소식이 아니므로 뺀다. 요령은 계속 둔다. */
    fun current(tips: List<Tip>, today: LocalDate = LocalDate.now()): List<Tip> {
        val limit = today.minusDays(60).toString()
        return tips.filter { !it.isNew || it.date >= limit }.ifEmpty { tips }
    }

    fun parse(text: String): TipFile {
        val root = JSONObject(text)
        val array = root.getJSONArray("tips")
        val names = root.optJSONObject("tools")?.let { o -> o.keys().asSequence().associateWith(o::getString) } ?: OLD_NAMES
        val tips = (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                Tip(
                    o.getString("id"), o.getString("tool"), o.getString("kind") == "new",
                    o.getString("title"), o.getString("body"), o.optString("try"),
                    o.getString("url"), o.getString("date"), o.optString("summary"),
                    names.getValue(o.getString("tool")),
                ).also {
                    // 공식 출처인지는 수집기가 검사한다. 여기서는 안전한 웹 주소인지만 본다.
                    val uri = URI(it.url)
                    require(uri.scheme == "https" && uri.host != null)
                    it.dateLabel
                }
            }.getOrNull()
        }.distinctBy { it.id }
        require(tips.isNotEmpty()) { "팁이 없음" }
        return TipFile(root.getString("updatedAt"), tips, names.filterKeys { id -> tips.any { it.tool == id } })
    }

    internal fun forget() { cached = null }
}

/** 다음에 보여 줄 팁을 고른다. */
object Picker {
    /**
     * 아직 안 본 팁이 있으면 새 소식을 먼저 보여 주고, 다 봤으면 본 지 오래된 것 중에서 고른다.
     * [shown]은 보여 준 순서대로 쌓인 id 목록이고 맨 뒤가 가장 최근이다.
     */
    fun pick(tips: List<Tip>, shown: List<String>, random: kotlin.random.Random = kotlin.random.Random): Tip? {
        if (tips.isEmpty()) return null
        val order = shown.withIndex().associate { (i, id) -> id to i }
        // 같은 원문에서 나온 팁은 내용이 이어지므로, 최근 세 번 안에 본 원문은 되도록 피한다.
        val recent = shown.takeLast(3).mapNotNull { id -> tips.find { it.id == id }?.url }
        fun List<Tip>.fresh() = filter { it.url !in recent }.ifEmpty { this }
        val unseen = tips.filter { it.id !in order }
        if (unseen.isNotEmpty()) {
            // 새 소식만 줄줄이 나오지 않게, 직전에 소식을 봤다면 이번에는 요령을 고른다.
            val lastWasNew = tips.find { it.id == shown.lastOrNull() }?.isNew == true
            val (news, howto) = unseen.partition { it.isNew }
            return if (news.isNotEmpty() && (!lastWasNew || howto.isEmpty())) news.fresh().maxBy { it.date }
            else howto.fresh().random(random)
        }
        val oldest = tips.sortedBy { order.getValue(it.id) }
        return oldest.take((oldest.size / 3).coerceAtLeast(1)).fresh().random(random)
    }
}
