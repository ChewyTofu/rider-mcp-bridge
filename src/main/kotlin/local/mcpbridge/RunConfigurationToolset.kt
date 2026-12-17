package local.mcpbridge

import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager

/**
 * 실행 구성 드롭다운(툴바에서 선택된 run configuration)을 MCP로 조회/전환한다.
 * 내장 도구에는 실행 구성 목록 조회(get_run_configurations)와 실행(execute_run_configuration)만 있고
 * 선택만 바꾸는 도구가 없어서, RunManager의 selectedConfiguration을 직접 바꾼다.
 * 실행은 하지 않는다. 실패는 McpExpectedError로 던져 batch_call 단계 실패 판정과 맞춘다.
 */
class RunConfigurationToolset : McpToolset {

    private fun normalizePath(p: String): String =
        p.replace('\\', '/').trimEnd('/').lowercase()

    private fun resolveProject(projectPath: String): Pair<Project?, String> {
        val open = ProjectManager.getInstance().openProjects.filter { !it.isDisposed }
        if (open.isEmpty()) return null to "no open project"
        if (projectPath.isNotBlank()) {
            val want = normalizePath(projectPath)
            val match = open.firstOrNull { normalizePath(it.basePath ?: "") == want }
                ?: open.firstOrNull { it.name.equals(projectPath, ignoreCase = true) }
            if (match != null) return match to ""
            return null to "project not open: $projectPath\nopen projects:\n" +
                open.joinToString("\n") { it.basePath ?: it.name }
        }
        if (open.size == 1) return open[0] to ""
        return null to "multiple projects open; specify projectPath:\n" +
            open.joinToString("\n") { it.basePath ?: it.name }
    }

    private fun <T> onEdt(block: () -> T): T {
        var result: T? = null
        var error: Throwable? = null
        ApplicationManager.getApplication().invokeAndWait {
            try { result = block() } catch (e: Throwable) { error = e }
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

    private fun settingsJson(s: RunnerAndConfigurationSettings, selected: RunnerAndConfigurationSettings?): String =
        "{\"name\":\"${esc(s.name)}\",\"type\":\"${esc(s.type.displayName)}\",\"selected\":${s === selected}}"

    private fun describe(project: Project, manager: RunManager): String {
        val selected = manager.selectedConfiguration
        val available = manager.allSettings.sortedBy { it.name.lowercase() }
        return "{\"project\":\"${esc(project.basePath ?: project.name)}\"," +
            "\"selected\":${if (selected == null) "null" else "\"${esc(selected.name)}\""}," +
            "\"available\":[${available.joinToString(",") { settingsJson(it, selected) }}]}"
    }

    @McpTool(name = "list_run_configurations")
    @McpDescription("Lists the run configurations of the open project and which one is selected in the toolbar dropdown. Example: list_run_configurations(). Returns a JSON string: project, selected (name or null), available [{name, type, selected}] sorted by name. Errors are MCP errors. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun list_run_configurations(targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: "")
        if (project == null) throw McpExpectedError(err)
        describe(project, RunManager.getInstance(project))
    }

    @McpTool(name = "select_run_configuration")
    @McpDescription("Selects the given run configuration in the toolbar dropdown without executing it. Example: select_run_configuration(name='Release'), using a name from list_run_configurations. The name matches case-insensitively; an unknown name returns an MCP error listing the available names, and a name shared by several configurations returns an ambiguous-name error listing their types; either way nothing changes. Returns a JSON string with project, selected name after the switch, and available configurations. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun select_run_configuration(name: String, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: "")
        if (project == null) throw McpExpectedError(err)
        val manager = RunManager.getInstance(project)
        val available = manager.allSettings
        if (available.isEmpty()) {
            throw McpExpectedError("no run configurations available for ${project.basePath ?: project.name}")
        }
        val candidates = available.filter { it.name.equals(name, ignoreCase = true) }
        val target = when {
            candidates.size == 1 -> candidates[0]
            candidates.isEmpty() -> throw McpExpectedError(
                "run configuration not available: $name\navailable:\n" +
                    available.sortedBy { it.name.lowercase() }.joinToString("\n") { it.name })
            else -> throw McpExpectedError(
                "ambiguous run configuration name: $name\ncandidates:\n" +
                    candidates.joinToString("\n") { "${it.name} (${it.type.displayName})" })
        }
        manager.selectedConfiguration = target
        describe(project, manager)
    }
}
