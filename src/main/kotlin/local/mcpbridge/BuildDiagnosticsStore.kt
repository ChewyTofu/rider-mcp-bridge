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

    fun get(projectPath: String? = null): String {
        if (projectPath.isNullOrBlank()) return latest.get()
        val key = normalize(projectPath)
        byProject[key]?.let { return it }
        // Allow a bare project name or a trailing path segment.
        val matches = byProject.entries.filter { it.key == key || it.key.endsWith("/" + key) }
        if (matches.size == 1) return matches[0].value
        return "{\"error\": \"no diagnostics for project: " + projectPath.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}"
    }
}
