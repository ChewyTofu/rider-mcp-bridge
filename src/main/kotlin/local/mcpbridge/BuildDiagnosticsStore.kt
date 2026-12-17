package local.mcpbridge

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

object BuildDiagnosticsStore {
    private val latest = AtomicReference("{}")
    private val byProject = ConcurrentHashMap<String, String>()

    fun normalize(path: String): String =
        path.replace('\\', '/').trim().trimEnd('/').lowercase()

    fun update(json: String, projectPath: String = "") {
        latest.set(json)
        if (projectPath.isNotBlank()) byProject[normalize(projectPath)] = json
    }

    /** 기록이 없거나 이름이 모호하면 null. 오류로 바꿀지는 호출자가 정한다. */
    fun get(projectPath: String? = null): String? {
        if (projectPath.isNullOrBlank()) return latest.get()
        val key = normalize(projectPath)
        byProject[key]?.let { return it }
        // Allow a bare project name or a trailing path segment.
        val matches = byProject.entries.filter { it.key == key || it.key.endsWith("/" + key) }
        if (matches.size == 1) return matches[0].value
        return null
    }
}
