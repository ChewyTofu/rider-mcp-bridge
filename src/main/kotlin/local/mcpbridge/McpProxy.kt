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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

object McpProxy {
    private val LOG = Logger.getInstance(McpProxy::class.java)
    @Volatile var port: Int = -1
        private set
    private var server: HttpServer? = null
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    /**
     * 토큰 인증. 시작할 때마다 새 토큰을 만들고 중지하면 버린다.
     * 값은 상태 파일의 `token=` 줄로만 나가고 로그에는 남기지 않는다.
     */
    private val auth = ProxyAuth()

    /** 상태 파일에 적을 현재 토큰. 프록시가 꺼져 있으면 null이라 줄 자체가 빠진다. */
    fun currentToken(): String? = if (server != null) auth.currentToken else null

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


    /** 로그에 남길 단독 호출 하나. JSON-RPC `tools/call` 요청에서 뽑는다. */
    private data class PendingCall(
        val id: String?,
        val name: String,
        val startedAt: Long,
        val projectKey: String?,
    )

    /**
     * 요청 본문에서 `tools/call`을 찾아 시작 로그를 남긴다.
     * 릴레이를 거치는 호출은 Rider 내장 도구와 이 플러그인 도구를 모두 포함한다.
     * 내부 MCP 포트에 직접 접속한 호출은 여기를 거치지 않아 남지 않는다.
     * 로그 실패가 중계를 막지 않도록 전부 감싼다.
     */
    private fun logToolCallsStart(body: ByteArray, headerProject: String?): List<PendingCall> {
        if (body.isEmpty()) return emptyList()
        return runCatching {
            val root = Json.parseToJsonElement(body.decodeToString())
            val requests = when (root) {
                is JsonArray -> root
                is JsonObject -> listOf(root)
                else -> emptyList()
            }
            requests.mapNotNull { request ->
                val obj = request as? JsonObject ?: return@mapNotNull null
                if ((obj["method"] as? JsonPrimitive)?.contentOrNull != "tools/call") {
                    return@mapNotNull null
                }
                val params = obj["params"] as? JsonObject ?: return@mapNotNull null
                val name = (params["name"] as? JsonPrimitive)?.contentOrNull
                    ?: return@mapNotNull null
                val arguments = params["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                // 프로젝트별 로그 분리: 인자의 rootFolder/projectPath를 먼저 보고,
                // 없으면 IJ_MCP_SERVER_PROJECT_PATH 헤더를 본다.
                val projectKey = McpCallLog.projectKeyFromArguments(arguments)
                    ?: McpCallLog.normalizeProjectKey(headerProject)
                McpCallLog.toolRun(name, arguments, projectKey)
                PendingCall(obj["id"]?.toString(), name, System.nanoTime(), projectKey)
            }
        }.getOrDefault(emptyList())
    }

    /** 응답 본문(JSON 또는 SSE)에서 호출 결과를 찾아 완료/실패 로그를 남긴다. */
    private fun logToolCallsDone(pending: List<PendingCall>, status: Int, responseBody: ByteArray) {
        if (pending.isEmpty()) return
        runCatching {
            val text = responseBody.decodeToString()
            val messages = mutableListOf<JsonObject>()
            runCatching { Json.parseToJsonElement(text) }.getOrNull()?.let { root ->
                when (root) {
                    is JsonArray -> root.forEach { (it as? JsonObject)?.let(messages::add) }
                    is JsonObject -> messages += root
                    else -> {}
                }
            }
            if (messages.isEmpty()) {
                // Streamable HTTP SSE: `data: {...}` 줄마다 JSON-RPC 메시지다.
                text.lineSequence()
                    .filter { it.startsWith("data:") }
                    .forEach { line ->
                        val data = line.removePrefix("data:").trim()
                        if (data.isNotEmpty() && data != "[DONE]") {
                            runCatching { Json.parseToJsonElement(data) as? JsonObject }
                                .getOrNull()?.let(messages::add)
                        }
                    }
            }
            for (call in pending) {
                val millis = (System.nanoTime() - call.startedAt) / 1_000_000
                val message = messages.firstOrNull { it["id"]?.toString() == call.id }
                    ?: messages.firstOrNull { it.containsKey("result") || it.containsKey("error") }
                val rpcError = message?.get("error") as? JsonObject
                val result = message?.get("result") as? JsonObject
                val isError = (result?.get("isError") as? JsonPrimitive)?.booleanOrNull == true
                when {
                    status !in 200..299 ->
                        McpCallLog.toolFail(call.name, "HTTP $status", millis, call.projectKey)
                    rpcError != null -> McpCallLog.toolFail(
                        call.name,
                        (rpcError["message"] as? JsonPrimitive)?.contentOrNull ?: "JSON-RPC error",
                        millis,
                        call.projectKey,
                    )
                    isError -> {
                        val content = result.get("content") as? JsonArray
                        val errorText = content?.firstNotNullOfOrNull { item ->
                            ((item as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                        } ?: "tool returned error"
                        McpCallLog.toolFail(call.name, errorText, millis, call.projectKey)
                    }
                    else -> McpCallLog.toolDone(call.name, millis, call.projectKey)
                }
            }
        }
    }

    private fun logToolCallsFailed(pending: List<PendingCall>, error: String) {
        pending.forEach { call ->
            runCatching {
                McpCallLog.toolFail(
                    call.name, error,
                    (System.nanoTime() - call.startedAt) / 1_000_000, call.projectKey,
                )
            }
        }
    }

    @Synchronized
    fun start(requestedPort: Int = 0): Int {
        if (server != null) { ProxySignalWatcher.writeStateFile(); return port }
        // 시작마다 토큰을 회전한다. 지난 실행의 토큰은 다시 통하지 않는다.
        auth.rotate()
        val s = try {
            HttpServer.create(InetSocketAddress("0.0.0.0", requestedPort), 0)
        } catch (e: Exception) {
            auth.clear()
            throw e
        }
        s.createContext("/") { exchange ->
            var pendingCalls: List<PendingCall> = emptyList()
            try {
                // 인증 먼저. 토큰 없는 접속과 틀린 토큰은 본문을 읽기도 전에
                // 401로 거부하고 내부 MCP Server로 전달하지 않는다.
                if (!auth.isAuthorized(exchange.requestHeaders.getFirst("Authorization"))) {
                    exchange.responseHeaders.set("WWW-Authenticate", "Bearer")
                    exchange.sendResponseHeaders(401, -1)
                    return@createContext
                }
                val body = exchange.requestBody.readBytes()
                pendingCalls = logToolCallsStart(
                    body,
                    exchange.requestHeaders.getFirst("IJ_MCP_SERVER_PROJECT_PATH"),
                )
                val base = resolveTargetBase()
                if (base == null) {
                    logToolCallsFailed(pendingCalls, "MCP Server endpoint not readable (HTTP 502)")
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
                // Expect와 Upgrade는 연결 단위 헤더라 본문을 이미 읽은 중계에서는
                // 전달하면 내부 서버가 502로 끊으므로 빼고 보낸다.
                // Authorization은 중계 인증용이라 내부 서버로 넘기지 않는다.
                exchange.requestHeaders.forEach { (k, v) ->
                    when {
                        k.equals("host", true) || k.equals("content-length", true) ||
                            k.equals("connection", true) || k.equals("expect", true) ||
                            k.equals("upgrade", true) || k.equals("authorization", true) -> {}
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
                logToolCallsDone(pendingCalls, resp.statusCode(), resp.body())
                exchange.sendResponseHeaders(resp.statusCode(), resp.body().size.toLong())
                exchange.responseBody.use { it.write(resp.body()) }
            } catch (e: Exception) {
                logToolCallsFailed(pendingCalls, "${e.javaClass.simpleName}: ${e.message}")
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
    fun stop() {
        server?.stop(0)
        server = null
        port = -1
        // 중지하면 토큰도 버린다. 상태 파일에서 token= 줄이 빠지고,
        // 다음 시작은 새 토큰을 만든다.
        auth.clear()
        ProxySignalWatcher.writeStateFile()
    }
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
