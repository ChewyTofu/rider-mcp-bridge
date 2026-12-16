package local.mcpbridge

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.ProjectManager
import com.jetbrains.rider.model.BuildEvent
import com.jetbrains.rider.model.BuildEventRef
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

object NotifyWriter {
    private val LOG = Logger.getInstance(NotifyWriter::class.java)

    fun write(projectPath: String = "", projectName: String = "", status: String, kind: String, operation: String,
              events: List<BuildEvent> = emptyList(),
              outputs: List<String> = emptyList(),
              logFileName: String = "", refs: List<BuildEventRef> = emptyList(), storagePath: String = "", storageText: String = "") {
        val project = ProjectManager.getInstance().openProjects.firstOrNull {
            BuildDiagnosticsStore.normalize(it.basePath ?: "") == BuildDiagnosticsStore.normalize(projectPath)
        }
        val resolvedProjectPath = projectPath.ifBlank { project?.basePath ?: "" }
        val resolvedProjectName = projectName.ifBlank { project?.name ?: "" }
        val timestamp = Instant.now().toString()
        val json = buildString {
            append("{\n")
            append("  \"status\": \"${escape(status)}\",\n")
            append("  \"kind\": \"${escape(kind)}\",\n")
            append("  \"operation\": \"${escape(operation)}\",\n")
            append("  \"project\": \"${escape(resolvedProjectName)}\",\n")
            append("  \"projectPath\": \"${escape(resolvedProjectPath)}\",\n")
            append("  \"logFileName\": \"${escape(logFileName)}\",\n")
            append("  \"eventsStoragePath\": \"${escape(storagePath)}\",\n")
            append("  \"storageText\": \"${escape(storageText)}\",\n")
            append("  \"refs\": [${refs.joinToString(",") { "\\\"" + escape(it.toString()) + "\\\"" }}],\n")
            append("  \"timestamp\": \"${escape(timestamp)}\",\n")
            append("  \"events\": [")
            events.forEachIndexed { i, e ->
                if (i > 0) append(",")
                append("\n    {\"kind\": \"${escape(e.kind.toString())}\", \"message\": \"${escape(e.message ?: "")}\", \"code\": \"${escape(e.code ?: "")}\", \"filePath\": \"${escape(e.filePath ?: "")}\", \"line\": ${e.line ?: "null"}, \"column\": ${e.column ?: "null"}}")
            }
            if (events.isNotEmpty()) append("\n  ")
            append("],\n")
            append("  \"outputs\": [")
            outputs.forEachIndexed { i, o ->
                if (i > 0) append(",")
                append("\n    \"${escape(o)}\"")
            }
            if (outputs.isNotEmpty()) append("\n  ")
            append("]\n}\n")
        }
        BuildDiagnosticsStore.update(json, resolvedProjectPath)    }

    private fun targetFile(projectPath: String): File {
        System.getenv("BUILD_NOTIFY_FILE")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        if (projectPath.isNotBlank()) return File(projectPath, ".build-notify.json")
        return File(System.getProperty("user.home"), ".rider-mcp-bridge.json")
    }

    private fun writeFileAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content, Charsets.UTF_8)
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun postLocalhost(json: String) {
        val url = System.getenv("BUILD_NOTIFY_URL")?.takeIf { it.isNotBlank() } ?: return
        val uri = URI(url); val host = uri.host ?: return
        if (host != "127.0.0.1" && host != "localhost" && host != "::1") return
        val conn = uri.toURL().openConnection() as HttpURLConnection
        conn.requestMethod = "POST"; conn.connectTimeout = 1000; conn.readTimeout = 1000; conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        conn.inputStream.use { it.readBytes() }; conn.disconnect()
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
}

