package local.mcpbridge

import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.jetbrains.rd.ide.model.RdConfigurationAndPlatform
import com.jetbrains.rider.projectView.SolutionConfigurationManager

/**
 * 솔루션 구성 드롭다운(구성 + 타깃 플랫폼)을 MCP로 조회/전환한다.
 * Rider 내부 API인 SolutionConfigurationManager를 쓴다.
 * 내장 build_solution_start에는 구성 인자가 없어서, 빌드 전에 이 도구로 활성 구성을 바꾼다.
 * 실패는 오류 문자열 반환이 아니라 McpExpectedError로 던진다.
 * 그래야 직접 호출의 isError와 batch_call의 단계 실패 판정이 모두 맞는다.
 */
class SolutionConfigurationToolset : McpToolset {

    private fun normalizePath(p: String): String =
        p.replace('\\', '/').trimEnd('/').lowercase()

    /** projectPath 지정 시 그 프로젝트, 없으면 열린 프로젝트가 하나일 때만. 여러 개면 목록과 함께 오류. */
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

    private fun pairJson(cp: RdConfigurationAndPlatform): String =
        "{\"configuration\":\"${esc(cp.configuration)}\",\"platform\":\"${esc(cp.platform)}\"}"

    private fun describe(project: Project, manager: SolutionConfigurationManager): String {
        val active = manager.activeConfigurationAndPlatform
        val available = manager.solutionConfigurationsAndPlatforms
            .sortedWith(compareBy({ it.configuration.lowercase() }, { it.platform.lowercase() }))
        return "{\"project\":\"${esc(project.basePath ?: project.name)}\"," +
            "\"active\":${if (active == null) "null" else pairJson(active)}," +
            "\"available\":[${available.joinToString(",") { pairJson(it) }}]}"
    }

    @McpTool(name = "list_solution_configurations")
    @McpDescription("Lists the solution configurations and target platforms of the open solution and which pair is active (the configuration/platform dropdown). Example: list_solution_configurations(). Returns a JSON string: project, active ({configuration, platform} or null), available [{configuration, platform}] sorted by configuration then platform. Errors are MCP errors. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun list_solution_configurations(targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: "")
        if (project == null) throw McpExpectedError(err)
        val manager = SolutionConfigurationManager.tryGetInstance(project)
            ?: throw McpExpectedError("no solution configuration manager for project: ${project.basePath ?: project.name} (not a solution project?)")
        describe(project, manager)
    }

    @McpTool(name = "set_solution_configuration")
    @McpDescription("Switches the active solution configuration (the configuration dropdown) to the given configuration. Example: set_solution_configuration(configuration='Debug', platform='Any CPU'), using names from list_solution_configurations. If platform is omitted, the only platform for that configuration is used, or the current platform is kept when several exist and that pair is available; otherwise it errors as ambiguous and changes nothing. Configuration and platform match case-insensitively and must exist; an unknown pair returns an MCP error listing the available pairs and changes nothing. Call this before build_solution_start, which has no configuration argument, to build with a specific configuration. Returns a JSON string with project, active pair after the switch, and available pairs. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun set_solution_configuration(configuration: String, platform: String? = null, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: "")
        if (project == null) throw McpExpectedError(err)
        val manager = SolutionConfigurationManager.tryGetInstance(project)
            ?: throw McpExpectedError("no solution configuration manager for project: ${project.basePath ?: project.name} (not a solution project?)")
        val available = manager.solutionConfigurationsAndPlatforms
        if (available.isEmpty()) {
            throw McpExpectedError("no solution configurations available yet for ${project.basePath ?: project.name} (solution may still be loading)")
        }
        val byConfiguration = available.filter { it.configuration.equals(configuration, ignoreCase = true) }
        val candidates = if (platform.isNullOrBlank()) byConfiguration
            else byConfiguration.filter { it.platform.equals(platform, ignoreCase = true) }
        val target: RdConfigurationAndPlatform = when {
            candidates.size == 1 -> candidates[0]
            candidates.isEmpty() ->
                throw McpExpectedError("configuration not available: $configuration" +
                    (if (platform.isNullOrBlank()) "" else " / $platform") +
                    "\navailable:\n" + available
                        .sortedWith(compareBy({ it.configuration.lowercase() }, { it.platform.lowercase() }))
                        .joinToString("\n") { "${it.configuration} / ${it.platform}" })
            else -> {
                // 플랫폼 생략 + 같은 구성에 플랫폼이 여럿이면 현재 플랫폼을 유지한다.
                val currentPlatform = manager.activeConfigurationAndPlatform?.platform
                candidates.firstOrNull { it.platform.equals(currentPlatform, ignoreCase = true) }
                    ?: throw McpExpectedError("ambiguous platform for configuration $configuration; specify platform:\n" +
                        candidates.joinToString("\n") { "${it.configuration} / ${it.platform}" })
            }
        }
        manager.activeConfigurationAndPlatform = target
        describe(project, manager)
    }
}
