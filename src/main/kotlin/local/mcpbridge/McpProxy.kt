package local.mcpbridge

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.sun.net.httpserver.HttpServer
import java.lang.reflect.InvocationTargetException
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.Executors

object McpProxy {
    private val LOG = Logger.getInstance(McpProxy::class.java)
    @Volatile var port: Int = -1
        private set
    private var server: HttpServer? = null
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    @Volatile private var lastTargetWarnAt: Long = 0

    /**
     * 중계 대상(Rider 내장 MCP Server)의 실제 주소를 가져온다.
     * Rider MCP Server 플러그인의 McpServerConnectionAddressProvider 서비스가
     * 알려주는 현재 host/port를 쓴다. 수동 지정은 없다. 자동 조회만 한다.
     * 내부 클래스라 버전이 바뀌면 깨질 수 있어 리플렉션으로 호출한다.
     * 조회에 실패하면 null을 반환한다. 기본 포트로 폴백하지 않는다:
     * Rider가 두 개면 그 포트는 다른 인스턴스의 MCP Server일 수 있어
     * 명령이 엉뚱한 Rider로 간다. 그 경우 프록시는 502를 반환한다.
     */
    fun resolveTargetBase(): String? {
        try {
            val cls = Class.forName("com.intellij.mcpserver.impl.util.network.McpServerConnectionAddressProvider")
            val provider = ApplicationManager.getApplication().getService(cls)
                ?: throw IllegalStateException("McpServerConnectionAddressProvider service not found")
            val host = cls.getMethod("getCurrentHost").invoke(provider) as String
            // MCP Server가 꺼져 있으면 getCurrentPort가 IllegalStateException을 던진다.
            val targetPort = cls.getMethod("getCurrentPort").invoke(provider) as Int
            return "http://${formatHost(host)}:$targetPort"
        } catch (e: Exception) {
            val cause = (e as? InvocationTargetException)?.targetException ?: e
            val now = System.currentTimeMillis()
            if (now - lastTargetWarnAt > 60_000) {
                lastTargetWarnAt = now
                LOG.warn("cannot read Rider MCP endpoint: $cause")
            }
            return null
        }
    }

    /** 툴윈도우/포트 파일 표시용 실제 대상 주소. */
    fun targetDescription(): String =
        resolveTargetBase() ?: "unknown (MCP Server endpoint not readable)"

    private fun formatHost(host: String): String =
        if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    @Synchronized
    fun start(requestedPort: Int = 0): Int {
        if (server != null) { ProxySignalWatcher.writeStateFile(); return port }
        val s = HttpServer.create(InetSocketAddress("0.0.0.0", requestedPort), 0)
        s.createContext("/") { exchange ->
            try {
                val body = exchange.requestBody.readBytes()
                val base = resolveTargetBase()
                if (base == null) {
                    exchange.sendResponseHeaders(502, -1)
                    return@createContext
                }
                val target = URI(base + exchange.requestURI.rawPath +
                    (exchange.requestURI.rawQuery?.let { "?$it" } ?: ""))
                val builder = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofMinutes(10))
                    .method(exchange.requestMethod,
                        if (body.isEmpty()) HttpRequest.BodyPublishers.noBody()
                        else HttpRequest.BodyPublishers.ofByteArray(body))
                // Rider MCP Server는 localhost가 아닌 Host/Origin/Referer를 거부한다(실측 403).
                // Host는 전달하지 않아 HttpClient가 대상 URI 기준으로 다시 붙이고,
                // Origin/Referer는 대상 엔드포인트 기준으로 다시 쓴다.
                exchange.requestHeaders.forEach { (k, v) ->
                    when {
                        k.equals("host", true) || k.equals("content-length", true) ||
                            k.equals("connection", true) -> {}
                        k.equals("origin", true) -> builder.header(k, base)
                        k.equals("referer", true) -> builder.header(k, "$base/")
                        else -> v.forEach { builder.header(k, it) }
                    }
                }
                val resp = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
                resp.headers().map().forEach { (k, v) ->
                    if (!k.equals("content-length", true) && !k.equals("transfer-encoding", true) &&
                        !k.equals("connection", true)) {
                        exchange.responseHeaders[k] = v
                    }
                }
                exchange.sendResponseHeaders(resp.statusCode(), resp.body().size.toLong())
                exchange.responseBody.use { it.write(resp.body()) }
            } catch (e: Exception) {
                LOG.warn("proxy failed", e)
                try { exchange.sendResponseHeaders(502, -1) } catch (_: Exception) {}
            }
        }
        s.executor = Executors.newCachedThreadPool()
        s.start()
        server = s
        port = s.address.port
        ProxySignalWatcher.writeStateFile()
        LOG.warn("MCP proxy listening on $port, target ${resolveTargetBase()}")
        return port
    }

    @Synchronized
    fun stop() { server?.stop(0); server = null; port = -1; ProxySignalWatcher.writeStateFile() }
}

class StopMcpProxyAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        McpProxy.stop()
        com.intellij.openapi.ui.Messages.showInfoMessage(e.project, "MCP proxy stopped", "Stop MCP Proxy")
    }
}

class StartMcpProxyAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val input = com.intellij.openapi.ui.Messages.showInputDialog(e.project, "Port (empty = auto)", "Start MCP Proxy", null)
        val port = McpProxy.start(input?.toIntOrNull() ?: 0)
        com.intellij.openapi.ui.Messages.showInfoMessage(e.project, "MCP proxy port: $port", "Start MCP Proxy")
    }
}
