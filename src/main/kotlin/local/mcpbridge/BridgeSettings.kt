package local.mcpbridge

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/**
 * 플러그인 설정.
 * signalDir가 비어 있으면 auto: 열린 프로젝트 폴더들.
 * 지정되면 그 폴더 하나만 감시/기록한다.
 * 중계 대상(내부 MCP 포트)은 설정하지 않는다. Rider에서 자동으로 받는다.
 */
@Service(Service.Level.APP)
@State(name = "RiderMcpBridgeSettings", storages = [Storage("rider-mcp-bridge.xml")])
class BridgeSettings : PersistentStateComponent<BridgeSettings.State> {
    data class State(var signalDir: String = "")

    private var state = State()

    override fun getState(): State = state
    override fun loadState(state: State) { this.state = state }

    var signalDir: String
        get() = state.signalDir
        set(value) { state.signalDir = value.trim() }

    companion object {
        fun getInstance(): BridgeSettings =
            ApplicationManager.getApplication().getService(BridgeSettings::class.java)
    }
}
