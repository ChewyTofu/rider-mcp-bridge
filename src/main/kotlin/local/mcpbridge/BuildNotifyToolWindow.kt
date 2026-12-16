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

        // MCP 호출 로그. Windows-MCP 서버 콘솔과 같은 형식·색감으로 표시한다.
        // 단독 호출은 릴레이 프록시가, batch_call 단계는 BatchToolset이 남긴다.
        val logPane = JTextPane()
        logPane.isEditable = false
        logPane.background = Color(0, 0, 0)
        logPane.foreground = Color(204, 204, 204)
        logPane.font = Font(Font.MONOSPACED, Font.PLAIN, 14)
        logPane.margin = java.awt.Insets(10, 14, 10, 14)
        val logScroll = JScrollPane(logPane)
        logScroll.preferredSize = Dimension(900, 480)
        logScroll.border = javax.swing.BorderFactory.createEmptyBorder()

        // Windows-MCP 콘솔 ANSI 색(dimension/magenta/cyan/green/red/yellow)의
        // xterm 표준 팔레트 값. 마커는 콘솔처럼 굵게 표시한다.
        fun segColor(color: McpCallLog.SegColor): Color = when (color) {
            McpCallLog.SegColor.DIM -> Color(128, 128, 128)
            McpCallLog.SegColor.MAGENTA -> Color(205, 0, 205)
            McpCallLog.SegColor.CYAN -> Color(0, 205, 205)
            McpCallLog.SegColor.GREEN -> Color(0, 205, 0)
            McpCallLog.SegColor.RED -> Color(205, 0, 0)
            McpCallLog.SegColor.YELLOW -> Color(205, 205, 0)
            McpCallLog.SegColor.DEFAULT -> Color(204, 204, 204)
        }

        fun appendLog(entry: McpCallLog.Entry) {
            if (entry.clear) {
                logPane.text = ""
                // 이 프로젝트 로그만 지운다. 프로젝트를 정할 수 없는 호출은 남긴다.
                entry.replay.forEach { appendLog(it) }
                return
            }
            val bar = logScroll.verticalScrollBar
            val atBottom = bar.value + bar.visibleAmount >= bar.maximum - 24
            val doc = logPane.styledDocument
            for (segment in entry.segments) {
                if (segment.text.isEmpty()) continue
                val attrs = SimpleAttributeSet()
                StyleConstants.setForeground(attrs, segColor(segment.color))
                StyleConstants.setFontFamily(attrs, Font.MONOSPACED)
                StyleConstants.setFontSize(attrs, 14)
                StyleConstants.setLineSpacing(attrs, 0.2f)
                StyleConstants.setBold(attrs, segment.bold)
                doc.insertString(doc.length, segment.text, attrs)
            }
            val newlineAttrs = SimpleAttributeSet()
            StyleConstants.setFontFamily(newlineAttrs, Font.MONOSPACED)
            StyleConstants.setFontSize(newlineAttrs, 14)
            StyleConstants.setLineSpacing(newlineAttrs, 0.2f)
            doc.insertString(doc.length, "\n", newlineAttrs)
            if (atBottom) {
                logPane.caretPosition = doc.length
            }
        }

        val logListener: (McpCallLog.Entry) -> Unit = { entry ->
            SwingUtilities.invokeLater { appendLog(entry) }
        }
        // 로그는 프로젝트별로 분리된다. 이 창은 자기 프로젝트 호출만 본다.
        val logProjectKey = McpCallLog.normalizeProjectKey(project.basePath ?: project.name)
        McpCallLog.addListener(logProjectKey, logListener).forEach { appendLog(it) }

        val clearLogBtn = JButton("Clear")
        clearLogBtn.addActionListener { McpCallLog.clear(logProjectKey) }
        val logHeader = JPanel(FlowLayout(FlowLayout.LEFT))
        logHeader.add(JBLabel("MCP log — ${project.name} — single tool calls and batch_call steps"))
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
        val logContent = ContentFactory.getInstance().createContent(logPanel, "MCP Log", false)
        logContent.setDisposer { McpCallLog.removeListener(logListener) }
        toolWindow.contentManager.addContent(logContent)
    }
}
