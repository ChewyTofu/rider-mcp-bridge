package local.mcpbridge
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
class BuildDiagnosticsToolset : McpToolset {
    @McpTool(name = "get_build_diagnostics")
    @McpDescription("Returns the latest recorded build diagnostics as a JSON string. Example: get_build_diagnostics(projectPath='C:/path/to/project'). Fields: status, kind, operation, project, projectPath, logFileName, eventsStoragePath, storageText, refs, timestamp, events [{kind, message, code, filePath, line, column}], outputs. projectPath may be missing from inputSchema, but pass it anyway; it matches a recorded project base path (slash direction, case, and trailing slash ignored), a project name, or a unique trailing path segment. Omit projectPath for the most recently recorded entry across projects, which may be a plugin-loaded entry after a project opens rather than a build; before anything is recorded it returns {}. An unknown or ambiguous projectPath returns {\"error\": ...} as a normal result, not an MCP error, so batch_call steps must check the text (for example expect notContains '\"error\"').")
    fun get_build_diagnostics(projectPath: String? = null): String = BuildDiagnosticsStore.get(projectPath)

    @McpTool(name = "proxy_start")
    @McpDescription("Starts the MCP relay proxy and returns 'port=<relay port>', updating this instance's state file. Example: proxy_start() for an automatic free port, or proxy_start(port=0) for the same; pass a specific port only when needed. If the proxy is already running, returns its current port and ignores the given port. The relay listens on all network interfaces without authentication, so anyone who can reach the port can call MCP tools with the Rider account's permissions; keep it on a trusted network only. If the proxy is stopped this tool is unreachable; use the start signal file instead.")
    fun proxy_start(port: Int? = null): String = "port=${McpProxy.start(port ?: 0)}"

    @McpTool(name = "proxy_stop")
    @McpDescription("Stops the MCP relay proxy, returns 'stopped', and updates this instance's state file to port=stopped; the state file itself remains for rediscovery. Example: proxy_stop(). This disconnects MCP over the proxy, including the caller's own connection; restart via the start signal file, not this tool.")
    fun proxy_stop(): String { McpProxy.stop(); return "stopped" }

    @McpTool(name = "proxy_status")
    @McpDescription("Returns the relay proxy state as one line, for example 'running port=<port> instance=<id> account=<windows account> pid=<pid> target=<internal MCP endpoint>', or 'stopped instance=...' when it is off. target is 'unknown' when Rider's internal MCP endpoint cannot be read. Example: proxy_status().")
    fun proxy_status(): String =
        (if (McpProxy.port > 0) "running port=${McpProxy.port}" else "stopped") +
            " instance=${BridgeInstance.id} account=${BridgeInstance.account} pid=${BridgeInstance.pid}" +
            " target=${McpProxy.resolveTargetBase() ?: "unknown"}"
}
