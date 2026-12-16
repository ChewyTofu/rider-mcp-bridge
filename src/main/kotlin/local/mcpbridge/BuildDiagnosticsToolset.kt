package local.mcpbridge
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
class BuildDiagnosticsToolset : McpToolset {
    @McpTool(name = "get_build_diagnostics")
    @McpDescription("Returns the latest Rider build result with diagnostics for the given projectPath (omit for the most recent build across projects): status, kind, operation, log file, events (message, code, file, line, column) and output.")
    fun get_build_diagnostics(projectPath: String? = null): String = BuildDiagnosticsStore.get(projectPath)

    @McpTool(name = "proxy_start")
    @McpDescription("Starts the MCP relay proxy on an automatic free port (or the given port) and updates this instance's state file with `port=<relay port>`. Returns the port. Note: if the proxy is stopped, this tool is unreachable; use the start signal file instead.")
    fun proxy_start(port: Int? = null): String = "port=${McpProxy.start(port ?: 0)}"

    @McpTool(name = "proxy_stop")
    @McpDescription("Stops the MCP relay proxy and updates this instance's state file to `port=stopped`; the state file itself remains. After this, MCP over the proxy is disconnected; restart via the start signal file.")
    fun proxy_stop(): String { McpProxy.stop(); return "stopped" }

    @McpTool(name = "proxy_status")
    @McpDescription("Returns whether the MCP relay proxy is running and its port, plus this instance's `instance`, `account`, `pid`, and internal MCP `target`.")
    fun proxy_status(): String =
        (if (McpProxy.port > 0) "running port=${McpProxy.port}" else "stopped") +
            " instance=${BridgeInstance.id} account=${BridgeInstance.account} pid=${BridgeInstance.pid}" +
            " target=${McpProxy.resolveTargetBase() ?: "unknown"}"
}
