package local.mcpbridge

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * `batch_call` 진행 로그를 **MCP Bridge** tool window에 터미널처럼 보여주기 위한
 * 인스턴스 단위 로그 버스.
 *
 * 로그는 Rider 인스턴스 전체에서 하나이며, 그 인스턴스의 모든 프로젝트
 * tool window가 같은 로그를 본다. 최근 [MAX_HISTORY]줄만 메모리에 남기고,
 * tool window를 새로 열면 그만큼 다시 표시한다. 파일에는 쓰지 않는다.
 *
 * 인자는 Windows-MCP 콘솔 로그와 같은 방식으로 구분한다.
 * `key="value"` 형태를 ` | `로 잇고, 긴 값은 잘라서 한 줄을 유지한다.
 */
object BatchCallLog {

    enum class Kind { START, STEP, OK, FAIL, INFO, CLEAR }

    data class Entry(val kind: Kind, val text: String)

    private const val MAX_HISTORY = 500
    private const val MAX_VALUE_CHARS = 240
    private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

    private val lock = Any()
    private val history = ArrayDeque<Entry>()
    private val listeners = mutableSetOf<(Entry) -> Unit>()
    private val batchIds = AtomicLong(0)

    fun nextBatchId(): Long = batchIds.incrementAndGet()

    fun append(kind: Kind, message: String) {
        val entry = Entry(kind, "${LocalTime.now().format(timeFormat)} $message")
        val targets = synchronized(lock) {
            history.addLast(entry)
            while (history.size > MAX_HISTORY) history.removeFirst()
            listeners.toList()
        }
        targets.forEach { listener -> runCatching { listener(entry) } }
    }

    /** 리스너를 등록하고, 지금까지 쌓인 로그를 돌려준다. */
    fun addListener(listener: (Entry) -> Unit): List<Entry> = synchronized(lock) {
        listeners += listener
        history.toList()
    }

    fun removeListener(listener: (Entry) -> Unit) {
        synchronized(lock) { listeners -= listener }
    }

    fun clear() {
        val targets = synchronized(lock) {
            history.clear()
            listeners.toList()
        }
        targets.forEach { listener -> runCatching { listener(Entry(Kind.CLEAR, "")) } }
    }

    /** 값을 한 줄짜리 따옴표 문자열로 만든다. 줄바꿈은 `\n`으로, 긴 값은 잘라서 표시한다. */
    fun quoted(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "\\r")
            .replace("\n", "\\n")
            .replace("\t", "\\t")
        val shown = if (escaped.length > MAX_VALUE_CHARS) {
            escaped.take(MAX_VALUE_CHARS) + "…"
        } else {
            escaped
        }
        return "\"$shown\""
    }

    private fun valueText(value: JsonElement): String =
        (value as? JsonPrimitive)?.contentOrNull ?: value.toString()

    /**
     * 인자 객체를 `key="value" | key2="value2"` 형태로 구분해 표시한다.
     * 인자가 없으면 빈 문자열을 돌려준다.
     */
    fun formatArguments(arguments: JsonObject): String =
        arguments.entries.joinToString(" | ") { (key, value) ->
            "$key=${quoted(valueText(value))}"
        }
}
