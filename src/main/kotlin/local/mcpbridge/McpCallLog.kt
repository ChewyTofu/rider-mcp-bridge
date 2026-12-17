package local.mcpbridge

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * MCP 도구 호출 로그를 **MCP Bridge** tool window에 보여주기 위한 인스턴스 단위 로그 버스.
 *
 * 형식과 색감은 Windows-MCP 서버 콘솔 로그(`console_log.py`)를 그대로 따른다.
 *
 * ```
 * +============================================================================+
 * | 18:03:11 [batch #1] >>  batch_call start | batch_call | steps=2 | ...
 * | 18:03:11   [batch #1 1/2] >>  run: list_solution_configurations | ...
 * | 18:03:11   [batch #1 1/2] OK  done: list_solution_configurations (12ms)
 * | 18:03:11 [batch #1] OK  batch_call done | ok=2 | failed=0 | skipped=0 (40ms)
 * +============================================================================+
 * 18:03:12 [tool] >>  run: get_file_text_by_path | pathInProject="..."
 * 18:03:12 [tool] OK  done: get_file_text_by_path (3ms)
 * ```
 *
 * - 시각은 dim, `[batch ...]` 라벨은 magenta, `[tool]` 라벨은 cyan이다.
 * - 마커는 굵게 표시하고 시작 `>>`는 cyan, `OK`는 green, `FAIL`은 red,
 *   `WARN`은 yellow, `--`는 기본색이다. 마커 뒤 공백까지 콘솔과 같은 간격이다.
 * - 묶음 줄은 `| `로 시작하고 단계 줄은 시각 뒤에 두 칸 더 들여쓴다.
 *   묶음 앞뒤에는 magenta `+===...===+` 경계선이 붙는다.
 *
 * 단독 호출은 릴레이 프록시([McpProxy])가 `tools/call` 요청을 보고 남기므로
 * Rider 내장 도구와 이 플러그인 도구 모두 포함된다.
 * 내부 MCP 포트에 직접 접속한 호출은 프록시를 거치지 않아 남지 않는다.
 * `batch_call` 안의 단계는 [BatchToolset]이 묶음 라벨로 남긴다.
 *
 * 로그는 프로젝트별로 분리된다. 각 프로젝트의 tool window는 자기 프로젝트
 * 호출만 보고, `Clear`도 그 프로젝트 로그만 지운다. 프로젝트를 정할 수 없는
 * 호출은 어느 프로젝트에도 속하지 않는 별도 묶음으로 남아 모든 프로젝트
 * tool window에 표시되지만, 한 프로젝트의 `Clear`로는 지워지지 않는다.
 * 프로젝트마다 최근 [MAX_HISTORY]줄만 메모리에 남기고, tool window를 새로
 * 열면 그만큼 다시 표시한다. 파일에는 쓰지 않는다.
 */
object McpCallLog {

    /** Windows-MCP 콘솔 ANSI 색에 대응하는 표시 색. */
    enum class SegColor { DIM, MAGENTA, CYAN, GREEN, RED, YELLOW, DEFAULT }

    data class Segment(val text: String, val color: SegColor, val bold: Boolean = false)

    data class Entry(
        val segments: List<Segment>,
        val clear: Boolean = false,
        val projectKey: String? = null,
        val seq: Long = 0,
        /** Clear 뒤에도 남는, 프로젝트를 정할 수 없는 호출 로그. */
        val replay: List<Entry> = emptyList(),
    )

    enum class Category(val color: SegColor) {
        BATCH(SegColor.MAGENTA),
        TOOL(SegColor.CYAN),
    }

    enum class Level(val marker: String, val color: SegColor) {
        OK("OK ", SegColor.GREEN),
        FAIL("FAIL", SegColor.RED),
        WARN("WARN", SegColor.YELLOW),
        START(">> ", SegColor.CYAN),
        INFO("-- ", SegColor.DEFAULT),
    }

    private const val MAX_HISTORY = 500
    private const val MAX_VALUE_CHARS = 100
    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val secretKey = Regex("(secret|password|passwd|token|auth|credential|api[_-]?key)", RegexOption.IGNORE_CASE)
    private val bearer = Regex("(?i)\\b(bearer)\\s+\\S+")

    private val lock = Any()
    /** 프로젝트 키별 로그. 키가 null이면 프로젝트를 정할 수 없는 호출이다. */
    private val historyByProject = mutableMapOf<String?, ArrayDeque<Entry>>()
    private val listeners = mutableMapOf<(Entry) -> Unit, String?>()
    private val batchIds = AtomicLong(0)
    private val entrySeq = AtomicLong(0)

    /**
     * 프로젝트 경로를 로그 분리 키로 정규화한다.
     * Windows 경로는 대소문자와 슬래시 방향이 달라도 같은 프로젝트다.
     */
    fun normalizeProjectKey(path: String?): String? {
        val normalized = path?.trim()?.replace('\\', '/')?.trimEnd('/')?.lowercase()
        return normalized?.takeIf { it.isNotEmpty() }
    }

    /** 인자 객체에서 대상 프로젝트 키를 뽑는다. 없으면 null이다. */
    fun projectKeyFromArguments(arguments: JsonObject): String? {
        for (key in listOf("targetProjectPath", "rootFolder", "projectPath")) {
            val value = (arguments[key] as? JsonPrimitive)?.contentOrNull
            normalizeProjectKey(value)?.let { return it }
        }
        // batch_call은 바깥 인자에 프로젝트가 없고 단계 인자에만 있을 수 있다.
        val callsText = (arguments["calls"] as? JsonPrimitive)?.contentOrNull
        val calls = callsText?.let {
            runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull()
        }
        if (calls != null) {
            for (call in calls) {
                val args = ((call as? JsonObject)?.get("arguments") as? JsonObject)
                    ?: ((call as? JsonObject)?.get("args") as? JsonObject)
                if (args != null) projectKeyFromArguments(args)?.let { return it }
            }
        }
        return null
    }

    fun nextBatchId(): Long = batchIds.incrementAndGet()

    private fun publish(entry: Entry) {
        val stored = entry.copy(seq = entrySeq.incrementAndGet())
        val targets = synchronized(lock) {
            val history = historyByProject.getOrPut(stored.projectKey) { ArrayDeque() }
            history.addLast(stored)
            while (history.size > MAX_HISTORY) history.removeFirst()
            // 자기 프로젝트 로그와, 프로젝트를 정할 수 없는 호출만 받는다.
            listeners.filterValues { it == stored.projectKey || stored.projectKey == null }
                .keys.toList()
        }
        targets.forEach { listener -> runCatching { listener(stored) } }
    }

    /**
     * 콘솔 한 줄을 남긴다. [bar]면 줄 앞에 `| `를, [indent]면 시각 뒤에
     * 두 칸을 더 넣는다(묶음 단계 줄).
     */
    fun log(
        category: Category,
        label: String,
        level: Level,
        message: String,
        bar: Boolean = false,
        indent: Boolean = false,
        projectKey: String? = null,
    ) {
        publish(
            Entry(
                listOf(
                    Segment(if (bar) "| " else "", SegColor.DEFAULT),
                    Segment(LocalTime.now().format(timeFormat), SegColor.DIM),
                    Segment(" " + if (indent) "  " else "", SegColor.DEFAULT),
                    Segment(label, category.color),
                    Segment(" ", SegColor.DEFAULT),
                    Segment(level.marker, level.color, bold = true),
                    Segment(" $message", SegColor.DEFAULT),
                ),
                projectKey = projectKey,
            )
        )
    }

    /** 묶음 경계선. Windows-MCP 콘솔과 같은 `+` + `=` 76개 + `+`, magenta. */
    fun border(projectKey: String? = null) {
        publish(
            Entry(
                listOf(Segment("+" + "=".repeat(76) + "+", SegColor.MAGENTA)),
                projectKey = projectKey,
            )
        )
    }

    /** 단독 호출 시작. 릴레이 프록시가 내장 도구까지 포함해 남긴다. */
    fun toolRun(name: String, arguments: JsonObject, projectKey: String? = null) {
        log(
            Category.TOOL, "[tool]", Level.START,
            "run: ${describeToolCall(name, arguments)}", projectKey = projectKey,
        )
    }

    fun toolDone(name: String, millis: Long, projectKey: String? = null) {
        log(Category.TOOL, "[tool]", Level.OK, "done: $name (${millis}ms)", projectKey = projectKey)
    }

    fun toolFail(name: String, error: String, millis: Long, projectKey: String? = null) {
        log(
            Category.TOOL, "[tool]", Level.FAIL,
            "failed: $name | error=${quoted(error)} | ${millis}ms", projectKey = projectKey,
        )
    }

    /**
     * [projectKey] 프로젝트 리스너를 등록하고, 그 프로젝트에 쌓인 로그와
     * 프로젝트를 정할 수 없는 호출 로그를 시간 순서로 돌려준다.
     */
    fun addListener(projectKey: String?, listener: (Entry) -> Unit): List<Entry> =
        synchronized(lock) {
            listeners[listener] = projectKey
            val own = historyByProject[projectKey].orEmpty()
            val unknown = if (projectKey == null) emptyList()
                else historyByProject[null].orEmpty()
            (own + unknown).sortedBy { it.seq }
        }

    fun removeListener(listener: (Entry) -> Unit) {
        synchronized(lock) { listeners -= listener }
    }

    /** [projectKey] 프로젝트 로그만 지운다. 다른 프로젝트 로그는 남는다. */
    fun clear(projectKey: String?) {
        val (targets, replay) = synchronized(lock) {
            historyByProject.remove(projectKey)
            val replay = if (projectKey == null) emptyList()
                else historyByProject[null].orEmpty().toList()
            listeners.filterValues { it == projectKey }.keys.toList() to replay
        }
        targets.forEach { listener ->
            runCatching {
                listener(
                    Entry(emptyList(), clear = true, projectKey = projectKey, replay = replay)
                )
            }
        }
    }

    /** Windows-MCP `_short`: 줄바꿈을 한 줄로 펴고 긴 값은 100자에서 자른다. */
    fun short(value: String): String {
        val text = bearer.replace(value) { "${it.groupValues[1]} <redacted>" }
            .replace("\r", " ")
            .replace("\n", "\\n")
        return if (text.length <= MAX_VALUE_CHARS) text else text.take(MAX_VALUE_CHARS) + "…"
    }

    /** 값을 한 줄짜리 따옴표 문자열로 만든다. */
    fun quoted(value: String): String = "\"${short(value)}\""

    /** Windows-MCP `_value`: 문자열만 따옴표, bool/null/숫자는 그대로, 목록·객체는 개수만. */
    fun valueText(key: String, value: JsonElement): String {
        if (secretKey.containsMatchIn(key)) return "<redacted>"
        return when (value) {
            is JsonNull -> "null"
            is JsonPrimitive -> if (value.isString) quoted(value.content) else short(value.content)
            is JsonArray -> "<${value.size} items>"
            is JsonObject -> "<${value.size} items>"
        }
    }

    /**
     * 인자 객체를 `key="value" | key2="value2"` 형태로 구분해 표시한다.
     * Windows-MCP와 같이 최대 8개까지만 보여주고 나머지는 `more_args`로 센다.
     */
    fun formatArguments(arguments: JsonObject): String {
        val entries = arguments.entries.toList()
        val parts = entries.take(8).map { (key, value) -> "$key=${valueText(key, value)}" }.toMutableList()
        if (entries.size > 8) parts += "more_args=${entries.size - 8}"
        return parts.joinToString(" | ")
    }

    /**
     * Windows-MCP `describe_tool_call`의 일반형.
     * `batch_call`은 단계 목록까지 펼쳐서 보여준다.
     */
    fun describeToolCall(name: String, arguments: JsonObject): String {
        if (name == "batch_call" || name.endsWith(".batch_call")) {
            val callsText = (arguments["calls"] as? JsonPrimitive)?.contentOrNull
            val calls = callsText?.let {
                runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull()
            }
            if (calls != null) {
                val steps = calls.take(10).mapIndexed { index, call ->
                    val obj = call as? JsonObject
                    val tool = (obj?.get("tool") as? JsonPrimitive)?.contentOrNull
                        ?: (obj?.get("name") as? JsonPrimitive)?.contentOrNull ?: "?"
                    val args = (obj?.get("arguments") as? JsonObject)
                        ?: (obj?.get("args") as? JsonObject) ?: JsonObject(emptyMap())
                    "${index + 1}) ${describeToolCall(tool, args)}"
                }
                val parts = mutableListOf(
                    "steps=${calls.size}",
                    "stopOnError=${valueText("stopOnError", arguments["stopOnError"] ?: JsonPrimitive(true))}",
                )
                arguments["timeoutSeconds"]?.let {
                    parts += "timeoutSeconds=${valueText("timeoutSeconds", it)}"
                }
                if (steps.isNotEmpty()) parts += "calls=[" + steps.joinToString("; ") + "]"
                if (calls.size > 10) parts += "more_steps=${calls.size - 10}"
                return "batch_call | " + parts.joinToString(" | ")
            }
        }
        if (arguments.isEmpty()) return "$name | args=<none>"
        return "$name | ${formatArguments(arguments)}"
    }
}
