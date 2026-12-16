package local.mcpbridge

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** 플러그인 로드 자체를 로그와 파일로 남기는 진단용. */
class BuildNotifyStartup : ProjectActivity {
    init {
        LOG.warn("BuildNotifyStartup created")
    }

    override suspend fun execute(project: Project) {
        LOG.warn("BuildNotifyStartup.execute project=${project.name} basePath=${project.basePath}")
        ProxySignalWatcher.ensureStarted()
        NotifyWriter.write(status = "plugin-loaded", kind = "postStartupActivity", operation = "")
    }

    companion object {
        private val LOG = Logger.getInstance(BuildNotifyStartup::class.java)
    }
}
