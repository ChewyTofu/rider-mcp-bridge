package local.mcpbridge

import com.intellij.ide.impl.ProjectUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.startup.ProjectActivity
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * 프로젝트 루트의 `linked-solutions.txt`에 적힌 다른 솔루션을 함께 연다.
 *
 * Rider는 솔루션 안에 다른 솔루션을 넣을 수 없고, 여러 솔루션은 별도 창으로 연다.
 * 그래서 폴더를 붙이는 대신, 이 프로젝트가 열릴 때 목록의 솔루션 파일을
 * 각각 새 창으로 열어 실제 솔루션으로 연다.
 *
 * 목록 파일이 없는 프로젝트에서는 아무것도 하지 않는다.
 * 줄마다 이 프로젝트 루트 기준 상대 경로 하나를 적고, `#`로 시작하는 줄과 빈 줄은 무시한다.
 * 경로는 코드에 하드코딩하지 않으며, 목록 파일이 원본이다.
 */
class LinkedSolutionsStartup : ProjectActivity {
    override suspend fun execute(project: Project) {
        val basePath = project.basePath ?: return
        val base = Path.of(basePath)
        val listFile = base.resolve(LIST_FILE_NAME)
        if (!Files.isRegularFile(listFile)) return

        val targets = try {
            Files.readAllLines(listFile)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { base.resolve(it).normalize() }
        } catch (e: Exception) {
            LOG.warn("linked solutions list read failed: $listFile", e)
            return
        }

        for (target in targets) {
            if (!Files.isRegularFile(target)) {
                LOG.warn("linked solution not found: $target")
                continue
            }
            if (isAlreadyOpen(target)) continue
            if (!OPENING.add(target)) continue
            ApplicationManager.getApplication().invokeLater {
                try {
                    if (!isAlreadyOpen(target)) {
                        LOG.warn("opening linked solution: $target")
                        ProjectUtil.openOrImport(target, null, true)
                    }
                } catch (e: Exception) {
                    LOG.warn("linked solution open failed: $target", e)
                } finally {
                    OPENING.remove(target)
                }
            }
        }
    }

    private fun isAlreadyOpen(target: Path): Boolean {
        val targetDir = target.parent ?: return false
        return ProjectManager.getInstance().openProjects.any { open ->
            val openBase = open.basePath?.let { Path.of(it).normalize() }
            val openFile = open.projectFilePath?.let { Path.of(it).normalize() }
            openBase == targetDir || openFile == target
        }
    }

    companion object {
        private const val LIST_FILE_NAME = "linked-solutions.txt"
        private val OPENING: MutableSet<Path> = ConcurrentHashMap.newKeySet()
        private val LOG = Logger.getInstance(LinkedSolutionsStartup::class.java)
    }
}
