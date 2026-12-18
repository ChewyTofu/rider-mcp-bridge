package local.mcpbridge

import com.intellij.ide.AppLifecycleListener
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.ProjectManager
import java.io.File
import java.nio.file.Files

/**
 * Windows MCP 경유 시작/중지 신호 감시.
 * 프록시가 꺼져 있으면 MCP 연결 자체가 안 되므로, 신호 파일로 명령을 받는다.
 * 자동 시작은 아니다. 신호가 없으면 아무것도 하지 않는다.
 *
 * 두 Rider 인스턴스 구분:
 * 파일명에 인스턴스 식별자(BridgeInstance.id, 계정+프로필 해시)를 넣는다.
 * - rider-mcp-bridge-<instance>-start.signal : 이 인스턴스만 소비
 * - rider-mcp-bridge-<instance>-stop.signal  : 이 인스턴스만 소비
 * - rider-mcp-bridge-<instance>.txt          : 이 인스턴스의 유일한 텍스트 파일
 * 같은 폴더를 두 인스턴스가 봐도 자기 파일만 보므로 경합하지 않는다.
 *
 * 텍스트 파일은 인스턴스당 하나만 남긴다. 발견 정보(instance/account/pid/target/
 * config/신호 파일 이름/project)와 프록시 상태(port=숫자 또는 port=stopped)를
 * 그 파일 하나에 다 적는다. 프록시가 켜져 있으면 인증 토큰(token=)도 적는다.
 * 토큰은 시작할 때마다 새로 만들고 중지하면 줄 자체를 뺀다.
 * 프록시만 중지하면(Rider는 켜짐) 지우는 대신
 * port=stopped로 다시 써서 다시 시작할 발견 정보를 남긴다.
 * Rider가 종료될 때는 자기 상태 파일을 삭제한다. 닫힌 Rider 파일이 남아
 * 살아 있는 것처럼 보이면 안 된다. 강제 종료로 남은 파일은 pid 생존 확인으로 거른다.
 * 시작할 때는 상태 파일을 새로 덮어써 pid/port/target이 현재 값임을 보장한다.
 * 이전 버전이 남긴 -port.txt / -instance.txt / 레거시 포트 파일은 자기 것일 때 정리한다.
 *
 * 기존 단일 Rider 사용법 호환:
 * 식별자 없는 기존 신호 이름(start/stop.signal)은 계속 소비한다.
 * 기존 신호는 원자적 이름 변경(claim)으로 한 인스턴스만 가져가고,
 * 신호 파일 내용에 instance=<id> 줄이 있으면 그 인스턴스만 가져간다.
 * 레거시 이름의 텍스트 파일은 만들지 않는다.
 *
 * 감시 위치: 기본값(auto)은 열린 프로젝트 폴더 전부.
 * 툴윈도우에서 경로를 지정하면(BridgeSettings.signalDir) 그 폴더 하나만 감시/기록한다.
 * 지정 폴더를 두 인스턴스가 공유해도 파일명이 갈라져 구분이 유지된다.
 */
object ProxySignalWatcher {
    private val LOG = Logger.getInstance(ProxySignalWatcher::class.java)
    private val started = java.util.concurrent.atomic.AtomicBoolean(false)
    private val shuttingDown = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastState: String = ""
    private val writtenFiles = mutableSetOf<String>()

    const val LEGACY_START_SIGNAL = "rider-mcp-bridge-start.signal"
    const val LEGACY_STOP_SIGNAL = "rider-mcp-bridge-stop.signal"
    private const val LEGACY_PORT_FILE = "rider-mcp-bridge-port.txt"

    fun startSignalName(): String = "rider-mcp-bridge-${BridgeInstance.id}-start.signal"
    fun stopSignalName(): String = "rider-mcp-bridge-${BridgeInstance.id}-stop.signal"
    fun stateFileName(): String = "rider-mcp-bridge-${BridgeInstance.id}.txt"

    /** 이전 버전이 쓰던 자기 텍스트 파일 이름들. 정리 대상. */
    private fun obsoleteFileNames(): List<String> = listOf(
        "rider-mcp-bridge-${BridgeInstance.id}-port.txt",
        "rider-mcp-bridge-${BridgeInstance.id}-instance.txt",
        LEGACY_PORT_FILE,
    )

    /** 감시/기록 대상 폴더들. 설정 경로가 있으면 그 폴더 하나, 없으면(auto) 열린 프로젝트 폴더들. */
    fun watchDirs(): List<File> {
        val configured = try { BridgeSettings.getInstance().signalDir } catch (_: Exception) { "" }
        if (configured.isNotBlank()) return listOf(File(configured))
        return openProjectPaths().map { File(it) }.distinctBy { it.path }
    }

    fun ensureStarted() {
        if (!started.compareAndSet(false, true)) return
        registerExitCleanup()
        // 이전 실행/버전이 남긴 낡은 텍스트 파일 정리(프록시는 아직 꺼져 있다)
        try { cleanupObsoleteFiles() } catch (_: Exception) {}
        // 시작 시 상태 파일을 새로 덮어써 pid/port/target이 현재 값임을 보장한다
        try {
            writeStateFile()
            lastState = stateKey(watchDirs())
        } catch (_: Exception) {}
        val t = Thread({
            LOG.warn("ProxySignalWatcher started instance=${BridgeInstance.id} account=${BridgeInstance.account} pid=${BridgeInstance.pid}")
            while (!shuttingDown.get()) {
                try {
                    val dirs = watchDirs()
                    for (dir in dirs) {
                        handleSignal(File(dir, startSignalName()), start = true)
                        handleSignal(File(dir, stopSignalName()), start = false)
                        handleSignal(File(dir, LEGACY_START_SIGNAL), start = true)
                        handleSignal(File(dir, LEGACY_STOP_SIGNAL), start = false)
                    }
                    // 프로젝트/설정/프록시/대상 변화 시 상태 파일 갱신
                    val state = stateKey(dirs)
                    if (state != lastState) {
                        lastState = state
                        writeStateFile()
                    }
                } catch (e: Exception) {
                    LOG.warn("ProxySignalWatcher failed", e)
                }
                Thread.sleep(1000)
            }
        }, "rider-mcp-bridge-signal-watcher")
        t.isDaemon = true
        t.start()
    }

    private fun stateKey(dirs: List<File>): String =
        dirs.joinToString("|") { it.path } + "#" +
            openProjectPaths().joinToString("|") + "#" +
            McpProxy.port + "#" +
            // 토큰 값 자체는 키에 넣지 않고 있음/없음만 본다.
            // 값 교체는 시작·중지 시점의 writeStateFile이 반영한다.
            (McpProxy.currentToken() != null) + "#" +
            (McpProxy.resolveTargetBase() ?: "unknown")

    /**
     * 신호 파일 하나를 처리한다.
     * 내용에 instance=<id>가 있으면 그 인스턴스만, 없으면 먼저 claim한 인스턴스가 가져간다.
     * claim은 같은 폴더 안 이름 변경이라 두 인스턴스가 동시에 시도해도 하나만 성공한다.
     */
    private fun handleSignal(signal: File, start: Boolean) {
        if (!signal.exists()) return
        val target = readInstanceTarget(signal)
        if (target != null && target != BridgeInstance.id) return
        val claimed = File(signal.parentFile, signal.name + ".claimed-" + BridgeInstance.id + "-" + BridgeInstance.pid)
        try {
            Files.move(signal.toPath(), claimed.toPath())
        } catch (_: Exception) {
            return // 다른 인스턴스가 먼저 가져갔거나 이미 사라짐
        }
        try {
            if (start) {
                val p = McpProxy.start(0)
                LOG.warn("ProxySignalWatcher start signal ${signal.path} -> port $p (instance=${BridgeInstance.id})")
            } else {
                McpProxy.stop()
                LOG.warn("ProxySignalWatcher stop signal ${signal.path} -> stopped (instance=${BridgeInstance.id})")
            }
        } finally {
            try { claimed.delete() } catch (_: Exception) {}
        }
    }

    /** 파일 내용의 instance=<id> 줄. 없으면 null(아무 인스턴스나 가능). */
    private fun readInstanceTarget(file: File): String? = try {
        file.readLines().firstOrNull { it.startsWith("instance=") }
            ?.removePrefix("instance=")?.trim()?.ifBlank { null }
    } catch (_: Exception) {
        null
    }

    fun openProjectPaths(): List<String> =
        ProjectManager.getInstance().openProjects
            .filter { !it.isDisposed }
            .mapNotNull { it.basePath }

    /**
     * 인스턴스의 유일한 텍스트 파일 기록.
     * 첫 줄 port=<숫자> 또는 port=stopped로 프록시 상태를 표현하고,
     * 이후 발견 정보와 프로젝트 목록을 적는다. 감시 중인 모든 폴더에 쓴다.
     */
    @Synchronized
    fun writeStateFile() {
        if (shuttingDown.get()) return // 종료 중에는 삭제한 파일을 다시 만들지 않는다
        val sb = StringBuilder()
        sb.append("port=").append(if (McpProxy.port > 0) McpProxy.port.toString() else "stopped").append("\n")
        // 인증 토큰. 켜져 있을 때만 적고, 꺼지면 줄을 빼서 옛 토큰이 남지 않게 한다.
        McpProxy.currentToken()?.let { sb.append("token=").append(it).append("\n") }
        sb.append("instance=").append(BridgeInstance.id).append("\n")
        sb.append("account=").append(BridgeInstance.account).append("\n")
        sb.append("pid=").append(BridgeInstance.pid).append("\n")
        sb.append("target=").append(McpProxy.resolveTargetBase() ?: "unknown").append("\n")
        sb.append("config=").append(BridgeInstance.configPath).append("\n")
        sb.append("startSignal=").append(startSignalName()).append("\n")
        sb.append("stopSignal=").append(stopSignalName()).append("\n")
        openProjectPaths().forEach { sb.append("project=").append(it).append("\n") }
        val dirs = watchDirs()
        val current = dirs.map { File(it, stateFileName()).path }.toSet()
        // 더 이상 감시하지 않는 위치의 자기 파일 정리
        for (old in writtenFiles.filter { it !in current }) {
            deleteIfOwn(File(old))
        }
        writtenFiles.retainAll(current)
        for (dir in dirs) {
            val file = File(dir, stateFileName())
            try {
                dir.mkdirs()
                file.writeText(sb.toString())
                writtenFiles.add(file.path)
            } catch (e: Exception) {
                LOG.warn("write failed: ${file.path}", e)
            }
        }
        cleanupObsoleteFiles()
    }

    /** 이전 버전의 텍스트 파일 중 자기 것 정리. 레거시 이름은 안에 자기 instance가 적힌 경우만. */
    @Synchronized
    private fun cleanupObsoleteFiles() {
        for (dir in watchDirs()) {
            for (name in obsoleteFileNames()) {
                deleteIfOwn(File(dir, name))
            }
        }
    }

    /**
     * Rider 종료 시 자기 상태 파일 삭제.
     * 정상 종료 경로(AppLifecycleListener)와 JVM 종료 훅 양쪽에 걸어,
     * 어느 쪽으로 닫혀도 파일이 남지 않게 한다. 강제 종료 시에는 둘 다 못 돌 수 있으며,
     * 그때 남은 파일은 읽는 쪽이 pid 생존 확인으로 거른다.
     */
    private fun registerExitCleanup() {
        try {
            ApplicationManager.getApplication().messageBus.connect()
                .subscribe(AppLifecycleListener.TOPIC, object : AppLifecycleListener {
                    override fun appWillBeClosed(isRestart: Boolean) {
                        deleteStateFilesOnExit()
                    }
                })
        } catch (e: Exception) {
            LOG.warn("AppLifecycleListener registration failed", e)
        }
        try {
            Runtime.getRuntime().addShutdownHook(Thread({ deleteStateFilesOnExit() }, "rider-mcp-bridge-exit-cleanup"))
        } catch (e: Exception) {
            LOG.warn("shutdown hook registration failed", e)
        }
    }

    @Synchronized
    private fun deleteStateFilesOnExit() {
        if (!shuttingDown.compareAndSet(false, true)) return
        val targets = writtenFiles.toMutableSet()
        try {
            for (dir in watchDirs()) targets.add(File(dir, stateFileName()).path)
        } catch (_: Exception) {}
        for (path in targets) deleteIfOwn(File(path))
        writtenFiles.clear()
        LOG.warn("ProxySignalWatcher exit cleanup: state file deleted instance=${BridgeInstance.id} pid=${BridgeInstance.pid}")
    }

    /** 자기 인스턴스 파일이거나, 레거시 이름 파일인데 안에 자기 instance가 적힌 경우만 삭제. */
    private fun deleteIfOwn(file: File) {
        try {
            if (file.name.contains(BridgeInstance.id) || readInstanceTarget(file) == BridgeInstance.id) {
                file.delete()
            }
        } catch (_: Exception) {}
    }
}
