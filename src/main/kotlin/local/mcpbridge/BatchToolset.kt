package local.mcpbridge

import com.intellij.mcpserver.McpCallAdditionalDataElement
import com.intellij.mcpserver.McpCallInfo
import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpTool
import com.intellij.mcpserver.McpToolCallResult
import com.intellij.mcpserver.McpToolCallResultContent
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool as McpToolAnnotation
import com.intellij.mcpserver.McpToolset
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.coroutines.coroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 여러 MCP 도구 호출을 순서대로 한 번에 실행하고 결과 묶음을 반환한다.
 *
 * 호출 대상은 현재 세션에 노출된 도구 목록(McpSessionHandler.mcpTools)뿐이다.
 * Exposed Tools에서 꺼진 도구는 세션 목록에 없으므로 묶음 호출로 되살아나지 않는다.
 * 내장 도구, MCP Server Extension 도구, 이 플러그인 도구를 모두 같은 경로로 부른다.
 *
 * 실패 처리: 기본은 실패한 단계에서 중단하고 이후 호출을 실행하지 않는다.
 * 계속 실행은 stopOnError=false를 명시했을 때만 한다.
 * 각 단계에 expect 조건을 붙일 수 있고, 불일치도 그 단계의 실패로 취급한다.
 *
 * timeoutSeconds를 주면 묶음 전체에 시간 제한이 걸린다. 단계별 제한이 아니라
 * 시작부터의 경과 시간(monotonic)으로 재며, 현재 단계에는 남은 시간만 준다.
 * 초과하면 그 단계의 코루틴 취소를 요청하고, 단계 실행 중 새로 생긴
 * Rider 하위 프로세스(터미널 명령 등)를 실제로 종료한 뒤 결과를 반환한다.
 * 취소에 응하지 않는 인프로세스 작업은 강제 종료할 수 없으므로,
 * 그 경우 stillRunning=true로 명시하고 결과를 반환한다.
 * 제한을 주지 않으면 기존 동작 그대로다.
 */
class BatchToolset : McpToolset {

    private fun normalizePath(p: String): String =
        p.replace('\\', '/').trimEnd('/').lowercase()

    /** 프로세스 식별자. pid 재사용을 가리기 위해 시작 시각까지 본다. */
    private data class ProcessIdentity(val pid: Long, val start: Instant?)

    private data class ProcessInfo(val pid: Long, val command: String?)

    /** 시간 초과한 단계를 취소·종료한 결과. */
    private data class TimeoutOutcome(
        /** 취소 요청 뒤 유예 시간 안에 단계 코루틴이 끝났는지. */
        val cancelled: Boolean,
        /** 끝나지 않은 코루틴이나 살아남은 하위 프로세스가 확인됐는지. */
        val stillRunning: Boolean,
        /** stillRunning이거나, 하위 프로세스 확인 자체가 불가능했는지. */
        val stillRunningPossible: Boolean,
        val killedProcesses: List<ProcessInfo>,
        val survivingProcesses: List<ProcessInfo>,
    )

    private fun identityOf(handle: ProcessHandle): ProcessIdentity =
        ProcessIdentity(handle.pid(), handle.info().startInstant().orElse(null))

    /**
     * 현재 Rider 하위 프로세스 전체의 스냅샷.
     * 조회에 실패하면 null을 반환한다. 빈 집합으로 속이면 시간 초과 때
     * 기존 하위 프로세스까지 전부 죽이게 되므로, 실패는 실패로 구분한다.
     */
    private fun descendantSnapshot(): Set<ProcessIdentity>? = try {
        ProcessHandle.current().descendants().use { stream ->
            stream.map { identityOf(it) }.toList().toSet()
        }
    } catch (e: Exception) {
        null
    }

    private fun currentDescendants(): List<ProcessHandle>? = try {
        ProcessHandle.current().descendants().use { it.toList() }
    } catch (e: Exception) {
        null
    }

    /**
     * 단계 실행 중 새로 생긴 하위 프로세스를 종료한다.
     * 터미널 도구처럼 코루틴 취소만으로는 명령 프로세스가 죽지 않는 경우를 위한 것이다.
     * (내장 execute_terminal_command는 자체 시간 초과에서도 프로세스를 죽이지 않는다.)
     *
     * 한계: 단계와 무관하게 그 사이 Rider가 새로 띄운 도우미 프로세스도 후보에 들어갈 수 있고,
     * Rider 프로세스 트리에서 스스로 분리(detach)한 프로세스는 찾을 수 없다.
     * 그래서 죽인 프로세스 목록을 결과에 그대로 보고한다.
     */
    private data class KillResult(
        val killed: List<ProcessInfo>,
        val surviving: List<ProcessInfo>,
        /** 하위 프로세스 목록 조회가 실패해 확인이 끝나지 않았는지. */
        val checkFailed: Boolean,
    )

    private suspend fun killNewDescendants(before: Set<ProcessIdentity>?): KillResult {
        if (before == null) return KillResult(emptyList(), emptyList(), checkFailed = true)
        val killed = mutableListOf<ProcessInfo>()
        val seen = mutableSetOf<ProcessIdentity>()
        // 종료 중에 새로 생긴 자식까지 잡기 위해 두 번 훑는다.
        repeat(2) {
            val candidates = currentDescendants()
                ?.filter { it.isAlive && identityOf(it) !in before && identityOf(it) !in seen }
                ?: return KillResult(killed, emptyList(), checkFailed = true)
            if (candidates.isEmpty()) return KillResult(killed, emptyList(), checkFailed = false)
            val infos = candidates.associate {
                identityOf(it) to ProcessInfo(it.pid(), it.info().command().orElse(null))
            }
            seen += infos.keys
            // 자식이 부모보다 늦게 시작하므로, 늦게 시작된 쪽부터 죽인다.
            val ordered = candidates.sortedByDescending {
                it.info().startInstant().orElse(Instant.EPOCH)
            }
            ordered.forEach { runCatching { it.destroy() } }
            waitUntilDead(ordered, KILL_WAIT)
            val survivors = ordered.filter { it.isAlive }
            if (survivors.isNotEmpty()) {
                survivors.forEach { runCatching { it.destroyForcibly() } }
                waitUntilDead(survivors, FORCE_KILL_WAIT)
            }
            killed += ordered.filter { !it.isAlive }.map { infos.getValue(identityOf(it)) }
            val stillAlive = ordered.filter { it.isAlive }
            if (stillAlive.isNotEmpty()) {
                return KillResult(
                    killed,
                    stillAlive.map { infos.getValue(identityOf(it)) },
                    checkFailed = false,
                )
            }
        }
        return KillResult(killed, emptyList(), checkFailed = false)
    }

    private suspend fun waitUntilDead(handles: List<ProcessHandle>, limit: Duration) {
        val mark = TimeSource.Monotonic.markNow()
        while (handles.any { it.isAlive } && mark.elapsedNow() < limit) {
            delay(50.milliseconds)
        }
    }

    /**
     * 시간 초과한 단계를 취소하고, 새로 생긴 하위 프로세스를 죽인다.
     * 취소에 응하지 않으면 유예 시간 뒤 포기하고 stillRunning으로 보고한다.
     * 그 코루틴은 분리된 채 뒤에서 계속 돌 수 있다.
     */
    private suspend fun cancelAndKill(
        deferred: Deferred<*>,
        before: Set<ProcessIdentity>?,
    ): TimeoutOutcome {
        deferred.cancel()
        withTimeoutOrNull(CANCEL_GRACE) { deferred.join() }
        val killResult = killNewDescendants(before)
        val killed = killResult.killed
        val surviving = killResult.surviving
        // 하위 프로세스가 죽으면서 단계가 끝날 수 있어 한 번 더 기다린다.
        if (!deferred.isCompleted && killed.isNotEmpty()) {
            withTimeoutOrNull(AFTER_KILL_GRACE) { deferred.join() }
        }
        val completed = deferred.isCompleted
        val stillRunning = !completed || surviving.isNotEmpty()
        return TimeoutOutcome(
            cancelled = completed,
            stillRunning = stillRunning,
            stillRunningPossible = stillRunning || killResult.checkFailed,
            killedProcesses = killed,
            survivingProcesses = surviving,
        )
    }


    /**
     * 공개 타입(인터페이스/공개 상위 클래스)에 선언된 메서드로 호출한다.
     * 구현 클래스가 비공개면(예: StateFlowImpl) 그 클래스의 public 메서드라도
     * IllegalAccessException이 나므로, 선언 타입이 공개인 메서드를 찾아 쓴다.
     * 못 찾으면 setAccessible로 연다.
     */
    private fun invokePublic(target: Any, name: String, vararg args: Any?): Any? {
        val argTypes = args.map { it?.javaClass }.toTypedArray()
        fun matches(m: java.lang.reflect.Method): Boolean =
            m.name == name && m.parameterCount == args.size &&
                m.parameterTypes.indices.all { i ->
                    val want = argTypes[i]
                    want == null || m.parameterTypes[i].isAssignableFrom(want) ||
                        (m.parameterTypes[i].isPrimitive && want == m.parameterTypes[i])
                }
        val seen = mutableSetOf<Class<*>>()
        val queue = ArrayDeque<Class<*>>()
        queue.add(target.javaClass)
        var fallback: java.lang.reflect.Method? = null
        while (queue.isNotEmpty()) {
            val cls = queue.removeFirst()
            if (!seen.add(cls)) continue
            for (m in cls.declaredMethods) {
                if (!matches(m)) continue
                if (java.lang.reflect.Modifier.isPublic(cls.modifiers) &&
                    java.lang.reflect.Modifier.isPublic(m.modifiers)
                ) {
                    return m.invoke(target, *args)
                }
                if (fallback == null) fallback = m
            }
            cls.superclass?.let { queue.add(it) }
            queue.addAll(cls.interfaces)
        }
        val m = fallback ?: throw NoSuchMethodException("$name on ${target.javaClass.name}")
        m.isAccessible = true
        return m.invoke(target, *args)
    }

    /** 현재 세션에 노출된 도구 목록. 세션 핸들러가 없으면 필터를 우회하지 않고 오류로 돌린다. */
    private fun sessionTools(info: McpCallInfo): List<McpTool> {
        val handler = invokePublic(info, "getSessionHandler\$intellij_mcpserver")
            ?: throw IllegalStateException("no MCP session handler in call context; batch_call needs a live session")
        val flow = invokePublic(handler, "getMcpTools")
            ?: throw IllegalStateException("session tool list unavailable")
        // flow의 구현 클래스는 비공개 StateFlowImpl이라 인터페이스 경유로 읽는다.
        val value = invokePublic(flow, "getValue")
        @Suppress("UNCHECKED_CAST")
        return value as? List<McpTool>
            ?: throw IllegalStateException("session tool list has unexpected type")
    }

    /** 하위 호출 인자에 projectPath/rootFolder가 있으면 그 프로젝트로, 없으면 부모 호출의 프로젝트를 쓴다. */
    private fun resolveProject(parent: McpCallInfo, args: JsonObject): Project? {
        val wanted = (args["projectPath"] as? JsonPrimitive)?.contentOrNull
            ?: (args["rootFolder"] as? JsonPrimitive)?.contentOrNull
        if (wanted.isNullOrBlank()) return parent.project
        val open = ProjectManager.getInstance().openProjects.filter { !it.isDisposed }
        return open.firstOrNull { normalizePath(it.basePath ?: "") == normalizePath(wanted) }
            ?: open.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
            ?: throw IllegalArgumentException(
                "project not open: $wanted\nopen projects:\n" +
                    open.joinToString("\n") { it.basePath ?: it.name }
            )
    }

    private fun childInfo(parent: McpCallInfo, tool: McpTool, args: JsonObject, project: Project?): McpCallInfo {
        val child = McpCallInfo(
            parent.callId,
            parent.clientInfo,
            project,
            tool.descriptor,
            args,
            parent.meta,
            parent.mcpSessionOptions,
            parent.headers,
            parent.sessionId,
        )
        // 세션 핸들러(노출 도구 목록, elicitation 등)를 부모와 공유한다.
        val handler = invokePublic(parent, "getSessionHandler\$intellij_mcpserver")
        if (handler != null) {
            runCatching { invokePublic(child, "setSessionHandler\$intellij_mcpserver", handler) }
        }
        return child
    }

    private fun resultText(result: McpToolCallResult): String =
        result.content.joinToString("\n") { c ->
            if (c is McpToolCallResultContent.Text) c.text else c.toString()
        }

    /** expect 조건 검사. 문제가 없으면 null, 불일치면 설명 문자열. */
    private fun checkExpect(expect: JsonObject?, result: McpToolCallResult): String? {
        if (expect == null) return null
        val text = resultText(result)
        val haystack = if (result.structuredContent != null) text + "\n" + result.structuredContent else text

        (expect["contains"] as? JsonPrimitive)?.contentOrNull?.let { needle ->
            if (needle !in haystack) return "expect.contains not found: $needle"
        }
        (expect["notContains"] as? JsonPrimitive)?.contentOrNull?.let { needle ->
            if (needle in haystack) return "expect.notContains found: $needle"
        }
        val field = (expect["jsonField"] as? JsonPrimitive)?.contentOrNull
        if (field != null) {
            val root: JsonElement = result.structuredContent
                ?: try {
                    Json.parseToJsonElement(text)
                } catch (e: Exception) {
                    return "expect.jsonField: result is not JSON (${e.message})"
                }
            var cur: JsonElement? = root
            for (part in field.split('.')) {
                cur = when (val c = cur) {
                    is JsonObject -> c[part]
                    is JsonArray -> part.toIntOrNull()?.let { c.getOrNull(it) }
                    else -> null
                } ?: return "expect.jsonField not present: $field"
            }
            val expected = expect["equals"]
            if (expected != null && cur != expected) {
                // 문자열/숫자 표기 차이를 흡수한다. 예: equals "3" vs 실제 3.
                val curText = (cur as? JsonPrimitive)?.contentOrNull
                val expText = (expected as? JsonPrimitive)?.contentOrNull
                if (curText == null || curText != expText) {
                    return "expect.jsonField $field: expected $expected but was $cur"
                }
            }
        }
        return null
    }

    @McpToolAnnotation(name = "batch_call")
    @McpDescription(
        "Runs several MCP tool calls in order in one request and returns all results together as a JSON string. " +
        "calls is a JSON array string; each step is {\"tool\":\"tool_name\",\"arguments\":{...},\"expect\":{...}} with arguments and expect optional (aliases \"name\" for tool and \"args\" for arguments are also accepted). " +
        "Example: batch_call(calls='[{\"tool\":\"list_solution_configurations\",\"arguments\":{}},{\"tool\":\"proxy_status\",\"arguments\":{},\"expect\":{\"contains\":\"running\"}}]'). " +
        "Any tool exposed in this session can be called (built-in, extension, and this plugin's tools); a tool turned off in Exposed Tools cannot be revived here. " +
        "tool may be the short name or the fully qualified name; an ambiguous short name fails that step and lists the fully qualified names. batch_call itself cannot be nested. " +
        "A step's arguments.projectPath or arguments.rootFolder selects that step's project (base path or project name); without either, the step inherits the parent batch_call call's project, so set the parent routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header, or per-step projectPath, when several projects are open. " +
        "Calls run sequentially in array order. By default the batch stops at the first failed step and later calls are not executed; pass stopOnError=false explicitly to continue after failures. " +
        "A step fails when its tool returns an MCP error, the tool is missing or ambiguous, nesting is attempted, or its expect check mismatches. Tools that return errors as normal text (this plugin's editor tools and get_build_diagnostics) do not fail the step by themselves; check them with expect. " +
        "expect may combine contains and notContains (substrings of the result text plus structuredContent) and jsonField (a dotted path such as a.b.0.c into structuredContent, or into the result text parsed as JSON) with an optional equals value; equals without jsonField is ignored, and unknown expect keys are ignored. " +
        "timeoutSeconds optionally limits the whole batch (not per step), measured from the start; it must be finite, greater than 0, and at most 86400, and may be fractional. " +
        "When it expires, the running step is cancelled and Rider descendant processes that appeared during that step (for example a terminal command) are killed before the result is returned, which can take a few seconds past the limit; later steps are not executed even with stopOnError=false. " +
        "Limits of that kill: a process that detached from Rider's process tree cannot be found, and an unrelated Rider helper process started during the step may be killed instead, which is why killedProcesses and survivingProcesses are reported. " +
        "In-process work that ignores cancellation cannot be forced to stop: then the step reports cancelled=false and stillRunning=true, and it may keep running in the background. " +
        "stillRunningPossible=true means the step may still be running, including when descendant processes could not be checked at all. " +
        "Text results have no size cap by default. Optional maxTextCharsPerCall and maxTotalTextChars (positive integers) cap text per step and across the batch, counting result text, error text, and structuredContent; omitted means unlimited. " +
        "Capped steps are marked truncated=true, a truncation marker is appended (so a capped text can exceed the cap by the marker), and structuredContent that no longer fits is returned as structuredText instead. Non-text content items are returned as their string form in content. " +
        "Invalid calls JSON, a non-array calls value, an invalid timeoutSeconds or text cap, or a missing session return a JSON string with a top-level error field as a normal result, not an MCP error; check for that field. " +
        "Progress (batch start, each step with its arguments, completion and failures) is shown in the MCP Log tab of that project's MCP Bridge tool window (logs are separated per project), in the same format as the Windows-MCP console log. " +
        "Returns JSON: {stopOnError, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, timedOut, elapsedSeconds, stoppedAt (step index or null), error? (validation failures only), results:[{index,tool,ok,error?,timedOut?,cancelled?,stillRunning?,stillRunningPossible?,killedProcesses?,survivingProcesses?,truncated?,content,structuredContent?,structuredText?}], notExecuted:[indices]}."
    )
    suspend fun batch_call(
        calls: String,
        stopOnError: Boolean? = null,
        timeoutSeconds: Double? = null,
        maxTextCharsPerCall: Int? = null,
        maxTotalTextChars: Int? = null,
    ): String {
        val startMark = TimeSource.Monotonic.markNow()
        val stop = stopOnError ?: true
        fun elapsedSeconds(): Double = startMark.elapsedNow().inWholeMilliseconds / 1000.0

        // MCP Bridge tool window 로그. Windows-MCP 콘솔과 같은 형식으로
        // 경계선, 시작, 단계, 완료/실패를 남긴다. 단계 수를 아는 뒤에
        // 시작 줄을 찍으므로, 그 전 실패는 경계선과 함께 바로 남긴다.
        val batchId = McpCallLog.nextBatchId()
        // 로그는 프로젝트별로 분리된다. 부모 호출의 프로젝트가 정해지기 전
        // 실패는 단계 인자의 rootFolder/projectPath로 프로젝트를 추정한다.
        var batchProjectKey: String? = McpCallLog.projectKeyFromArguments(
            buildJsonObject { put("calls", JsonPrimitive(calls)) }
        )
        var logOpened = false
        fun logBatchStart(stepsText: String) {
            McpCallLog.border(batchProjectKey)
            logOpened = true
            McpCallLog.log(
                McpCallLog.Category.BATCH, "[batch #$batchId]", McpCallLog.Level.START,
                "batch_call start | $stepsText", bar = true, projectKey = batchProjectKey,
            )
        }
        fun logBatchFailure(message: String) {
            if (!logOpened) {
                logBatchStart(
                    "batch_call | stopOnError=$stop" +
                        (timeoutSeconds?.let { " | timeoutSeconds=$it" } ?: "")
                )
            }
            McpCallLog.log(
                McpCallLog.Category.BATCH, "[batch #$batchId]", McpCallLog.Level.FAIL,
                "failed: batch_call | error=${McpCallLog.quoted(message)}" +
                    " | ${startMark.elapsedNow().inWholeMilliseconds}ms",
                bar = true, projectKey = batchProjectKey,
            )
            McpCallLog.border(batchProjectKey)
            logOpened = false
        }

        val parsed = try {
            Json.parseToJsonElement(calls)
        } catch (e: Exception) {
            logBatchFailure("calls is not valid JSON: ${e.message}")
            return errorJson(stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null, "calls is not valid JSON: ${e.message}", emptyList(), emptyList(), elapsedSeconds())
        }
        val steps = (parsed as? JsonArray)
            ?: run {
                logBatchFailure("calls must be a JSON array of {tool, arguments}")
                return errorJson(stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null, "calls must be a JSON array of {tool, arguments}", emptyList(), emptyList(), elapsedSeconds())
            }

        if (timeoutSeconds != null &&
            (!timeoutSeconds.isFinite() || timeoutSeconds <= 0.0 || timeoutSeconds > MAX_TIMEOUT_SECONDS)
        ) {
            logBatchFailure(
                "timeoutSeconds must be finite, greater than 0, and at most $MAX_TIMEOUT_SECONDS: $timeoutSeconds"
            )
            return errorJson(
                stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null,
                "timeoutSeconds must be finite, greater than 0, and at most $MAX_TIMEOUT_SECONDS: $timeoutSeconds",
                emptyList(), steps.indices.toList(), elapsedSeconds(),
            )
        }
        for ((name, limit) in listOf(
            "maxTextCharsPerCall" to maxTextCharsPerCall,
            "maxTotalTextChars" to maxTotalTextChars,
        )) {
            if (limit != null && limit <= 0) {
                logBatchFailure("$name must be a positive integer number of characters: $limit")
                return errorJson(
                    stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null,
                    "$name must be a positive integer number of characters: $limit",
                    emptyList(), steps.indices.toList(), elapsedSeconds(),
                )
            }
        }
        val deadline: Duration? = timeoutSeconds?.seconds

        val parent = coroutineContext[McpCallAdditionalDataElement.Key]?.additionalData
            ?: run {
                logBatchFailure("no MCP call context; batch_call must be called through the MCP server")
                return errorJson(stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null, "no MCP call context; batch_call must be called through the MCP server", emptyList(), steps.indices.toList(), elapsedSeconds())
            }
        batchProjectKey = McpCallLog.normalizeProjectKey(parent.project?.basePath ?: parent.project?.name)
            ?: batchProjectKey
        val tools = try {
            sessionTools(parent)
        } catch (e: Exception) {
            logBatchFailure("cannot list session tools: ${e.message}")
            return errorJson(stop, timeoutSeconds, maxTextCharsPerCall, maxTotalTextChars, null, "cannot list session tools: ${e.message}", emptyList(), steps.indices.toList(), elapsedSeconds())
        }

        logBatchStart(
            McpCallLog.describeToolCall(
                "batch_call",
                buildJsonObject {
                    put("calls", JsonPrimitive(calls))
                    put("stopOnError", JsonPrimitive(stop))
                    if (timeoutSeconds != null) put("timeoutSeconds", JsonPrimitive(timeoutSeconds))
                },
            )
        )

        val results = mutableListOf<JsonObject>()
        var totalTextUsed = 0
        var stoppedAt: Int? = null
        var timedOut = false
        var okCount = 0

        stepLoop@ for ((index, stepEl) in steps.withIndex()) {
            // 앞 단계들에서 이미 제한을 넘겼으면 이 단계는 시작하지 않는다.
            if (deadline != null && startMark.elapsedNow() >= deadline) {
                timedOut = true
                stoppedAt = index
                break
            }
            val stepMark = TimeSource.Monotonic.markNow()
            val step = stepEl as? JsonObject
            val toolName = step?.let {
                (it["tool"] as? JsonPrimitive)?.contentOrNull
                    ?: (it["name"] as? JsonPrimitive)?.contentOrNull
            }
            val logArguments = (step?.get("arguments") as? JsonObject)
                ?: (step?.get("args") as? JsonObject)
                ?: JsonObject(emptyMap())
            val argumentsText = McpCallLog.formatArguments(logArguments)
            val expectText = (step?.get("expect") as? JsonObject)
                ?.let { "expect=${McpCallLog.quoted(it.toString())}" }
            McpCallLog.log(
                McpCallLog.Category.BATCH, "[batch #$batchId ${index + 1}/${steps.size}]",
                McpCallLog.Level.START,
                "run: ${toolName ?: "(missing tool)"}" +
                    (if (argumentsText.isEmpty()) " | args=<none>" else " | $argumentsText") +
                    (if (expectText == null) "" else " | $expectText"),
                bar = true, indent = true, projectKey = batchProjectKey,
            )
            var failure: String? = null
            var content: List<String> = emptyList()
            var structured: JsonObject? = null
            var timeoutOutcome: TimeoutOutcome? = null

            if (step == null || toolName.isNullOrBlank()) {
                failure = "step must be an object with a tool name"
            } else if (toolName == "batch_call" || toolName.endsWith(".batch_call")) {
                failure = "batch_call cannot be nested"
            } else {
                val args = (step["arguments"] as? JsonObject)
                    ?: (step["args"] as? JsonObject)
                    ?: JsonObject(emptyMap())
                val matches = tools.filter {
                    it.descriptor.fullyQualifiedName == toolName || it.descriptor.name == toolName
                }
                val tool = when {
                    matches.size == 1 -> matches[0]
                    matches.isEmpty() -> null.also { failure = "tool not exposed in this session: $toolName" }
                    else -> matches.firstOrNull { it.descriptor.fullyQualifiedName == toolName }
                        ?: null.also {
                            failure = "ambiguous tool name: $toolName; use fully qualified name: " +
                                matches.joinToString(", ") { m -> m.descriptor.fullyQualifiedName }
                        }
                }
                if (tool != null) {
                    try {
                        val project = resolveProject(parent, args)
                        val child = childInfo(parent, tool, args, project)
                        val remaining = deadline?.let { it - startMark.elapsedNow() }
                        if (remaining != null && remaining <= Duration.ZERO) {
                            // 단계 준비 중에 제한을 넘겼다. 이 단계는 시작하지 않는다.
                            timedOut = true
                            stoppedAt = index
                            break@stepLoop
                        }
                        val result: McpToolCallResult? = if (remaining == null) {
                            withContext(McpCallAdditionalDataElement(child)) {
                                tool.call(args)
                            }
                        } else {
                            // 취소에 응하지 않는 단계가 있어도 결과를 돌려줄 수 있게
                            // 단계를 분리된 코루틴으로 돌리고 남은 시간만큼만 기다린다.
                            val beforeProcesses = descendantSnapshot()
                            val stepJob = SupervisorJob()
                            val deferred = CoroutineScope(coroutineContext + stepJob).async {
                                withContext(McpCallAdditionalDataElement(child)) {
                                    tool.call(args)
                                }
                            }
                            // 묶음 자체가 취소되면(연결 종료 등) 단계도 함께 취소한다.
                            // 시간 초과는 부모 취소가 아니므로 여기서 걸리지 않는다.
                            val cancelOnParentCancel = coroutineContext[Job]
                                ?.invokeOnCompletion { cause ->
                                    if (cause is CancellationException) deferred.cancel()
                                }
                            val completed = try {
                                withTimeoutOrNull(remaining) { deferred.await() }
                            } finally {
                                cancelOnParentCancel?.dispose()
                            }
                            if (completed != null) {
                                completed
                            } else {
                                timedOut = true
                                timeoutOutcome = withContext(NonCancellable) {
                                    cancelAndKill(deferred, beforeProcesses)
                                }
                                null
                            }
                        }
                        if (result != null) {
                            content = result.content.map { c ->
                                if (c is McpToolCallResultContent.Text) c.text else c.toString()
                            }
                            structured = result.structuredContent
                            if (result.isError) {
                                failure = "tool returned error"
                            } else {
                                failure = checkExpect(step["expect"] as? JsonObject, result)
                            }
                        } else {
                            val outcome = timeoutOutcome
                            failure = buildString {
                                append("batch timeout after $timeoutSeconds seconds at step $index")
                                if (outcome != null) {
                                    if (outcome.killedProcesses.isNotEmpty()) {
                                        append(
                                            "; killed ${outcome.killedProcesses.size} descendant process(es): " +
                                                outcome.killedProcesses.joinToString(", ") { "pid=${it.pid}" }
                                        )
                                    }
                                    if (outcome.stillRunning) {
                                        append(
                                            "; the step could not be confirmed stopped " +
                                                "(in-process work ignoring cancellation, or a surviving process) " +
                                                "and may still be running"
                                        )
                                    } else if (outcome.stillRunningPossible) {
                                        append(
                                            "; the step was cancelled, but descendant processes " +
                                                "could not be checked, so subprocess work may still be running"
                                        )
                                    } else {
                                        append("; the step was cancelled")
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        McpCallLog.log(
                            McpCallLog.Category.BATCH, "[batch #$batchId ${index + 1}/${steps.size}]",
                            McpCallLog.Level.FAIL,
                            "failed: $toolName | error=${McpCallLog.quoted("cancelled")}" +
                                " | ${stepMark.elapsedNow().inWholeMilliseconds}ms",
                            bar = true, indent = true, projectKey = batchProjectKey,
                        )
                        logBatchFailure("cancelled at step ${index + 1}")
                        throw e
                    } catch (e: McpExpectedError) {
                        failure = e.mcpErrorText
                        structured = e.mcpErrorStructureContent
                    } catch (e: Exception) {
                        failure = "${e.javaClass.simpleName}: ${e.message}"
                    }
                }
            }

            val stepMillis = stepMark.elapsedNow().inWholeMilliseconds
            if (failure == null) {
                okCount++
                McpCallLog.log(
                    McpCallLog.Category.BATCH, "[batch #$batchId ${index + 1}/${steps.size}]",
                    McpCallLog.Level.OK,
                    "done: ${toolName ?: "(missing tool)"} (${stepMillis}ms)",
                    bar = true, indent = true, projectKey = batchProjectKey,
                )
            } else {
                McpCallLog.log(
                    McpCallLog.Category.BATCH, "[batch #$batchId ${index + 1}/${steps.size}]",
                    McpCallLog.Level.FAIL,
                    "failed: ${toolName ?: "(missing tool)"}" +
                        " | error=${McpCallLog.quoted(failure)} | ${stepMillis}ms",
                    bar = true, indent = true, projectKey = batchProjectKey,
                )
            }

            // 결과 크기 제한은 호출자가 준 경우에만 적용한다. 기본은 무제한이다.
            var stepBudget: Int? = maxTextCharsPerCall
            if (maxTotalTextChars != null) {
                val remaining = maxOf(maxTotalTextChars - totalTextUsed, 0)
                stepBudget = if (stepBudget == null) remaining else minOf(stepBudget, remaining)
            }
            var stepUsed = 0
            var truncated = false
            fun capText(text: String): String {
                val budget = stepBudget ?: return text.also { stepUsed += it.length }
                val allowed = maxOf(budget - stepUsed, 0)
                if (text.length <= allowed) {
                    stepUsed += text.length
                    return text
                }
                truncated = true
                val cut = text.take(allowed) + "…<truncated, ${text.length} chars total>"
                stepUsed += cut.length
                return cut
            }
            val cappedContent = content.map { capText(it) }
            val cappedFailure = failure?.let { capText(it) }
            var structuredText: String? = null
            if (structured != null && stepBudget != null) {
                val rendered = structured.toString()
                if (rendered.length > maxOf(stepBudget - stepUsed, 0)) {
                    structuredText = capText(rendered)
                    structured = null
                } else {
                    stepUsed += rendered.length
                }
            } else if (structured != null) {
                stepUsed += structured.toString().length
            }
            totalTextUsed += stepUsed

            results += buildJsonObject {
                put("index", index)
                put("tool", toolName ?: "")
                put("ok", failure == null)
                if (cappedFailure != null) put("error", cappedFailure)
                timeoutOutcome?.let { outcome ->
                    put("timedOut", true)
                    put("cancelled", outcome.cancelled)
                    put("stillRunning", outcome.stillRunning)
                    put("stillRunningPossible", outcome.stillRunningPossible)
                    put("killedProcesses", processInfoArray(outcome.killedProcesses))
                    put("survivingProcesses", processInfoArray(outcome.survivingProcesses))
                }
                if (truncated) put("truncated", true)
                put("content", buildJsonArray { cappedContent.forEach { add(JsonPrimitive(it)) } })
                if (structured != null) put("structuredContent", structured)
                if (structuredText != null) put("structuredText", structuredText)
            }

            // 시간 초과는 stopOnError=false여도 여기서 멈춘다. 남은 시간이 없다.
            if (timeoutOutcome != null || (failure != null && stop)) {
                stoppedAt = index
                break
            }
        }

        val executed = results.size
        val notExecuted = if (stoppedAt != null) (executed until steps.size).toList() else emptyList()
        // Windows-MCP와 같이 건너뛴 단계를 하나씩 WARN으로 남긴다.
        for (skippedIndex in notExecuted) {
            val skippedStep = steps[skippedIndex] as? JsonObject
            val skippedTool = (skippedStep?.get("tool") as? JsonPrimitive)?.contentOrNull
                ?: (skippedStep?.get("name") as? JsonPrimitive)?.contentOrNull ?: "?"
            McpCallLog.log(
                McpCallLog.Category.BATCH, "[batch #$batchId]", McpCallLog.Level.WARN,
                "${skippedIndex + 1}/${steps.size} skipped | tool=$skippedTool" +
                    (stoppedAt?.let { " | stopped_at_step=${it + 1}" } ?: ""),
                bar = true, projectKey = batchProjectKey,
            )
        }
        val failedCount = executed - okCount
        // Windows-MCP 콘솔의 수준 판정과 같다: 시간 초과나 건너뜀이 있으면 WARN,
        // 그 외에는 실패가 있어도 완료 줄은 OK다.
        val doneLevel = if (timedOut || notExecuted.isNotEmpty()) {
            McpCallLog.Level.WARN
        } else {
            McpCallLog.Level.OK
        }
        McpCallLog.log(
            McpCallLog.Category.BATCH, "[batch #$batchId]", doneLevel,
            "batch_call done | ok=$okCount | failed=$failedCount | skipped=${notExecuted.size}" +
                (stoppedAt?.let { " | stopped_at_step=${it + 1}" } ?: "") +
                (if (timedOut) " | timed_out=true" else "") +
                " (${startMark.elapsedNow().inWholeMilliseconds}ms)",
            bar = true, projectKey = batchProjectKey,
        )
        McpCallLog.border(batchProjectKey)
        logOpened = false
        return buildJsonObject {
            put("stopOnError", stop)
            put("timeoutSeconds", timeoutSecondsJson(timeoutSeconds))
            put("maxTextCharsPerCall", maxTextCharsPerCall?.let { JsonPrimitive(it) } ?: JsonNull)
            put("maxTotalTextChars", maxTotalTextChars?.let { JsonPrimitive(it) } ?: JsonNull)
            put("timedOut", timedOut)
            put("elapsedSeconds", elapsedSeconds())
            put("stoppedAt", stoppedAt?.let { JsonPrimitive(it) } ?: JsonNull)
            put("results", JsonArray(results))
            put("notExecuted", buildJsonArray { notExecuted.forEach { add(JsonPrimitive(it)) } })
        }.toString()
    }

    private companion object {
        /** timeoutSeconds 상한. 넘치거나 사실상 무제한인 값을 막는다. */
        const val MAX_TIMEOUT_SECONDS = 86_400.0

        /** 시간 초과 뒤 단계 코루틴이 취소에 응하기를 기다리는 시간. */
        val CANCEL_GRACE = 2.seconds

        /** 하위 프로세스를 죽인 뒤 단계가 끝나기를 다시 기다리는 시간. */
        val AFTER_KILL_GRACE = 1.seconds

        /** destroy() 뒤 프로세스 종료를 기다리는 시간. */
        val KILL_WAIT = 2.seconds

        /** destroyForcibly() 뒤 프로세스 종료를 기다리는 시간. */
        val FORCE_KILL_WAIT = 1.seconds
    }

    /** 유한하지 않은 값은 JSON 숫자로 쓸 수 없어 null로 보고한다. */
    private fun timeoutSecondsJson(timeoutSeconds: Double?): JsonElement =
        timeoutSeconds?.takeIf { it.isFinite() }?.let { JsonPrimitive(it) } ?: JsonNull

    private fun processInfoArray(processes: List<ProcessInfo>): JsonArray = buildJsonArray {
        processes.forEach { process ->
            add(buildJsonObject {
                put("pid", process.pid)
                if (process.command != null) put("command", process.command)
            })
        }
    }

    private fun errorJson(
        stop: Boolean,
        timeoutSeconds: Double?,
        maxTextCharsPerCall: Int?,
        maxTotalTextChars: Int?,
        stoppedAt: Int?,
        message: String,
        results: List<JsonObject>,
        notExecuted: List<Int>,
        elapsedSeconds: Double,
    ): String = buildJsonObject {
        put("stopOnError", stop)
        put("timeoutSeconds", timeoutSecondsJson(timeoutSeconds))
        put("maxTextCharsPerCall", maxTextCharsPerCall?.let { JsonPrimitive(it) } ?: JsonNull)
        put("maxTotalTextChars", maxTotalTextChars?.let { JsonPrimitive(it) } ?: JsonNull)
        put("timedOut", false)
        put("elapsedSeconds", elapsedSeconds)
        put("stoppedAt", stoppedAt?.let { JsonPrimitive(it) } ?: JsonNull)
        put("error", message)
        put("results", JsonArray(results))
        put("notExecuted", buildJsonArray { notExecuted.forEach { add(JsonPrimitive(it)) } })
    }.toString()
}
