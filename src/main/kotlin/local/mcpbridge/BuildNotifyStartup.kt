package local.mcpbridge

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** 프로젝트가 열릴 때 신호 감시자를 시작한다. 빌드 진단 기록은 남기지 않는다. */
class BuildNotifyStartup : ProjectActivity {
    init {
        LOG.warn("BuildNotifyStartup created")
    }

    override suspend fun execute(project: Project) {
        LOG.warn("BuildNotifyStartup.execute project=${project.name} basePath=${project.basePath}")
        ProxySignalWatcher.ensureStarted()
    }

    companion object {
        private val LOG = Logger.getInstance(BuildNotifyStartup::class.java)
    }
}
