package local.mcpbridge
import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
class BuildDiagnosticsToolset : McpToolset {
    @McpTool(name = "get_build_diagnostics")
    @McpDescription("Returns the latest recorded build diagnostics as a JSON string. Example: get_build_diagnostics(targetProjectPath='C:/path/to/project'). Fields: status, kind, operation, project, projectPath, logFileName, eventsStoragePath, storageText, refs, timestamp, events [{kind, message, code, filePath, line, column}], outputs. targetProjectPath matches a recorded project base path (slash direction, case, and trailing slash ignored), a project name, or a unique trailing path segment. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both for the most recently recorded build entry across projects; plugin startup does not record an entry, and before any build is recorded it returns {}. An unknown or ambiguous project, or a project with no recorded build yet, returns an MCP error.")
    fun get_build_diagnostics(targetProjectPath: String? = null, projectPath: String? = null): String {
        val wanted = targetProjectPath ?: projectPath
        return BuildDiagnosticsStore.get(wanted)
            ?: throw McpExpectedError("no build diagnostics recorded for project: $wanted (unknown, ambiguous, or no build recorded yet; pass the exact project base path)")
    }

    @McpTool(name = "proxy_start")
    @McpDescription("Starts the MCP relay proxy and returns 'port=<relay port>', updating this instance's state file. Example: proxy_start() for an automatic free port, or proxy_start(port=0) for the same; pass a specific port only when needed. If the proxy is already running, returns its current port and ignores the given port. The relay listens on all network interfaces and requires token authentication: each start generates a fresh token, writes it as the token= line of this instance's state file, and clients must send it as an 'Authorization: Bearer <token>' header; requests without the header or with a wrong token get HTTP 401 and are not forwarded. The token value is never returned by this tool or written to logs. If the proxy is stopped this tool is unreachable; use the start signal file instead.")
    fun proxy_start(port: Int? = null): String = "port=${McpProxy.start(port ?: 0)}"

    @McpTool(name = "proxy_stop")
    @McpDescription("Stops the MCP relay proxy, returns 'stopped', and updates this instance's state file to port=stopped without a token= line; the state file itself remains for rediscovery. Example: proxy_stop(). Stopping discards the current token, so the next start generates a new one and the old token no longer works. This disconnects MCP over the proxy, including the caller's own connection; restart via the start signal file, not this tool.")
    fun proxy_stop(): String { McpProxy.stop(); return "stopped" }

    @McpTool(name = "proxy_status")
    @McpDescription("Returns the relay proxy state as one line, for example 'running port=<port> auth=bearer instance=<id> account=<windows account> pid=<pid> target=<internal MCP endpoint>', or 'stopped instance=...' when it is off. auth=bearer means clients must send the state file's token= value as an 'Authorization: Bearer <token>' header; the token value itself is never returned. target is 'unknown' when Rider's internal MCP endpoint cannot be read. Example: proxy_status().")
    fun proxy_status(): String =
        (if (McpProxy.port > 0) "running port=${McpProxy.port} auth=bearer" else "stopped") +
            " instance=${BridgeInstance.id} account=${BridgeInstance.account} pid=${BridgeInstance.pid}" +
            " target=${McpProxy.resolveTargetBase() ?: "unknown"}"
}
