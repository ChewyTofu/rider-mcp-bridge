package local.mcpbridge

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import javax.swing.JButton
import javax.swing.JScrollPane
import javax.swing.JTextPane
import javax.swing.text.SimpleAttributeSet
import javax.swing.text.StyleConstants
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.Timer

class BuildNotifyToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val status = JBLabel("● Stopped")
        status.foreground = Color.GRAY
        val instanceLabel = JBLabel(
            "Instance: ${BridgeInstance.id} (account ${BridgeInstance.account}, pid ${BridgeInstance.pid})"
        )
        val portField = JBTextField(8)
        portField.emptyText.text = "auto"
        val startBtn = JButton("Start")
        val stopBtn = JButton("Stop")
        stopBtn.isEnabled = false

        // 신호/상태 파일 위치. 비어 있거나 auto면 열린 프로젝트 폴더들.
        // Save 버튼 없이 입력 변경/포커스 이탈 시 즉시 적용한다.
        val dirField = JBTextField(36)
        dirField.emptyText.text = "auto (project folders)"
        dirField.text = try { BridgeSettings.getInstance().signalDir } catch (_: Exception) { "" }
        val dirsLabel = JBLabel("")
        val descLabel = JBLabel("")

        fun applyDir() {
            val value = dirField.text.trim()
            try {
                BridgeSettings.getInstance().signalDir =
                    if (value.isEmpty() || value.equals("auto", true)) "" else value
            } catch (_: Exception) {}
            // 새 위치에 상태 파일 다시 기록(낡은 위치는 정리됨)
            try { ProxySignalWatcher.writeStateFile() } catch (_: Exception) {}
        }
        dirField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = applyDir()
            override fun removeUpdate(e: DocumentEvent) = applyDir()
            override fun changedUpdate(e: DocumentEvent) = applyDir()
        })
        dirField.addFocusListener(object : FocusAdapter() {
            override fun focusLost(e: FocusEvent) = applyDir()
        })

        // batch_call 로그. 터미널처럼 어두운 배경에 단계별 색으로 표시한다.
        val logPane = JTextPane()
        logPane.isEditable = false
        logPane.background = Color(30, 30, 30)
        logPane.foreground = Color(220, 220, 220)
        logPane.font = Font(Font.MONOSPACED, Font.PLAIN, 14)
        logPane.margin = java.awt.Insets(10, 14, 10, 14)
        val logScroll = JScrollPane(logPane)
        logScroll.preferredSize = Dimension(900, 480)
        logScroll.border = javax.swing.BorderFactory.createEmptyBorder()

        fun logColor(kind: BatchCallLog.Kind): Color = when (kind) {
            BatchCallLog.Kind.START -> Color(0, 200, 220)
            BatchCallLog.Kind.STEP -> Color(220, 220, 220)
            BatchCallLog.Kind.OK -> Color(90, 205, 130)
            BatchCallLog.Kind.FAIL -> Color(255, 100, 100)
            BatchCallLog.Kind.INFO -> Color(165, 165, 165)
            BatchCallLog.Kind.CLEAR -> Color(220, 220, 220)
        }

        fun appendLog(entry: BatchCallLog.Entry) {
            if (entry.kind == BatchCallLog.Kind.CLEAR) {
                logPane.text = ""
                return
            }
            val bar = logScroll.verticalScrollBar
            val atBottom = bar.value + bar.visibleAmount >= bar.maximum - 24
            val attrs = SimpleAttributeSet()
            StyleConstants.setForeground(attrs, logColor(entry.kind))
            StyleConstants.setFontFamily(attrs, Font.MONOSPACED)
            StyleConstants.setFontSize(attrs, 14)
            StyleConstants.setLineSpacing(attrs, 0.35f)
            StyleConstants.setSpaceBelow(attrs, 4f)
            if (entry.kind == BatchCallLog.Kind.START || entry.kind == BatchCallLog.Kind.FAIL) {
                StyleConstants.setBold(attrs, true)
            }
            if (entry.kind == BatchCallLog.Kind.START) {
                StyleConstants.setSpaceAbove(attrs, 10f)
                StyleConstants.setBackground(attrs, Color(18, 42, 52))
            }
            val doc = logPane.styledDocument
            doc.insertString(doc.length, entry.text + "\n", attrs)
            if (atBottom) {
                logPane.caretPosition = doc.length
            }
        }

        val logListener: (BatchCallLog.Entry) -> Unit = { entry ->
            SwingUtilities.invokeLater { appendLog(entry) }
        }
        BatchCallLog.addListener(logListener).forEach { appendLog(it) }

        val clearLogBtn = JButton("Clear")
        clearLogBtn.addActionListener { BatchCallLog.clear() }
        val logHeader = JPanel(FlowLayout(FlowLayout.LEFT))
        logHeader.add(JBLabel("batch_call log — start / steps / completion / failure"))
        logHeader.add(clearLogBtn)
        val logPanel = JPanel(BorderLayout())
        logPanel.add(logHeader, BorderLayout.NORTH)
        logPanel.add(logScroll, BorderLayout.CENTER)

        fun refresh() {
            val running = McpProxy.port > 0
            status.text = if (running) "● Running on port ${McpProxy.port}" else "● Stopped"
            status.foreground = if (running) Color(0, 160, 0) else Color.GRAY
            startBtn.isEnabled = !running
            stopBtn.isEnabled = running
            portField.isEnabled = !running
            val dirs = try { ProxySignalWatcher.watchDirs().joinToString(", ") { it.path } } catch (_: Exception) { "" }
            dirsLabel.text = "<html>Signal/state folder(s): $dirs<br/>" +
                "This instance's files: ${ProxySignalWatcher.startSignalName()}, " +
                "${ProxySignalWatcher.stopSignalName()}, ${ProxySignalWatcher.stateFileName()}</html>"
            val target = try { McpProxy.targetDescription() } catch (_: Exception) { "unknown" }
            descLabel.text = "<html>Relays external MCP requests to Rider ($target).<br/>Leave relay port empty for auto. The internal MCP port is read from Rider automatically.<br/>Leave signal folder empty (auto) to use the open project folders; changes apply immediately.<br/>MCP tools include build diagnostics, editor tools, solution and run configuration tools, and batch_call.</html>"
        }
        startBtn.addActionListener {
            Thread {
                try { McpProxy.start(portField.text.toIntOrNull() ?: 0) } catch (_: Exception) {}
                SwingUtilities.invokeLater { refresh() }
            }.start()
        }
        stopBtn.addActionListener { McpProxy.stop(); refresh() }
        val top = JPanel(BorderLayout())
        val statusRow = JPanel(FlowLayout(FlowLayout.LEFT))
        statusRow.add(status)
        val instanceRow = JPanel(FlowLayout(FlowLayout.LEFT))
        instanceRow.add(instanceLabel)
        top.add(statusRow, BorderLayout.NORTH)
        top.add(instanceRow, BorderLayout.SOUTH)
        val controls = JPanel(FlowLayout(FlowLayout.LEFT))
        controls.add(JBLabel("Relay port:"))
        controls.add(portField)
        controls.add(startBtn)
        controls.add(stopBtn)
        val dirControls = JPanel(FlowLayout(FlowLayout.LEFT))
        dirControls.add(JBLabel("Signal folder:"))
        dirControls.add(dirField)
        // Signal folder를 Relay port보다 위에 둔다
        val center = JPanel(BorderLayout())
        center.add(dirControls, BorderLayout.NORTH)
        val middle = JPanel(BorderLayout())
        middle.add(controls, BorderLayout.NORTH)
        middle.add(dirsLabel, BorderLayout.SOUTH)
        center.add(middle, BorderLayout.CENTER)
        val controlsPanel = JPanel(BorderLayout())
        controlsPanel.add(top, BorderLayout.NORTH)
        controlsPanel.add(center, BorderLayout.CENTER)
        val panel = JPanel(BorderLayout())
        panel.add(controlsPanel, BorderLayout.NORTH)
        panel.add(descLabel, BorderLayout.SOUTH)

        val timer = Timer(1000) { refresh() }
        timer.start()
        refresh()
        val proxyContent = ContentFactory.getInstance().createContent(panel, "MCP Proxy", false)
        proxyContent.setDisposer { timer.stop() }
        toolWindow.contentManager.addContent(proxyContent)
        val logContent = ContentFactory.getInstance().createContent(logPanel, "batch_call Log", false)
        logContent.setDisposer { BatchCallLog.removeListener(logListener) }
        toolWindow.contentManager.addContent(logContent)
    }
}
