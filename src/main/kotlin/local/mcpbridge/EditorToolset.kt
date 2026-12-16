package local.mcpbridge

import com.intellij.ide.bookmark.Bookmark
import com.intellij.ide.bookmark.BookmarkType
import com.intellij.ide.bookmark.BookmarksManager
import com.intellij.ide.bookmark.FileBookmark
import com.intellij.ide.bookmark.LineBookmark
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.xdebugger.XDebuggerManager
import com.intellij.xdebugger.breakpoints.XBreakpointProperties
import com.intellij.xdebugger.breakpoints.XBreakpointType
import com.intellij.xdebugger.breakpoints.XLineBreakpoint
import com.intellij.xdebugger.breakpoints.XLineBreakpointType
import java.io.File

class EditorToolset : McpToolset {

    private fun normalizePath(p: String): String =
        p.replace('\\', '/').trimEnd('/').lowercase()

    /** projectPath 지정 시 그 프로젝트, 없으면 열린 프로젝트가 하나일 때만. 여러 개면 목록과 함께 오류. */
    private fun resolveProject(projectPath: String): Pair<Project?, String> {
        val open = ProjectManager.getInstance().openProjects.filter { !it.isDisposed }
        if (open.isEmpty()) return null to "no open project"
        if (projectPath.isNotBlank()) {
            val want = normalizePath(projectPath)
            val match = open.firstOrNull { normalizePath(it.basePath ?: "") == want }
                ?: open.firstOrNull { it.name.equals(projectPath, ignoreCase = true) }
            if (match != null) return match to ""
            return null to "project not open: $projectPath\nopen projects:\n" +
                open.joinToString("\n") { it.basePath ?: it.name }
        }
        if (open.size == 1) return open[0] to ""
        return null to "multiple projects open; specify projectPath:\n" +
            open.joinToString("\n") { it.basePath ?: it.name }
    }

    private fun resolve(project: Project, filePath: String): VirtualFile? {
        val file = if (File(filePath).isAbsolute) File(filePath) else File(project.basePath ?: "", filePath)
        return LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file)
    }

    private fun <T> onEdt(block: () -> T): T {
        var result: T? = null
        var error: Throwable? = null
        ApplicationManager.getApplication().invokeAndWait {
            try { result = block() } catch (e: Throwable) { error = e }
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun bookmarkLine(b: Bookmark): Int = if (b is LineBookmark) b.line + 1 else -1
    private fun bookmarkPath(b: Bookmark): String = if (b is FileBookmark) b.file.path else b.attributes.toString()

    private fun findBookmark(project: Project, listName: String, filePath: String, line: Int): Pair<com.intellij.ide.bookmark.BookmarkGroup, Bookmark>? {
        val manager = BookmarksManager.getInstance(project) ?: return null
        val vf = resolve(project, filePath) ?: return null
        val groups = if (listName.isNullOrBlank()) manager.groups.filterNotNull() else listOfNotNull(manager.getGroup(listName ?: ""))
        for (group in groups) {
            for (b in group.getBookmarks()) {
                if (b is FileBookmark && b.file.path == vf.path && bookmarkLine(b) == line) return group to b
            }
        }
        return null
    }

    /** BookmarksManager.createBookmark(Object)는 OpenFileDescriptor를 받지 않는다.
        LineBookmarkProvider.createBookmark(VirtualFile, line)을 리플렉션으로 호출한다. */
    private fun createLineBookmark(project: Project, vf: VirtualFile, line: Int): Pair<Bookmark?, String> {
        return try {
            val providers = com.intellij.ide.bookmark.BookmarkProvider.EP.getExtensions(project)
            val provider = providers.firstOrNull { it.javaClass.name.endsWith("LineBookmarkProvider") }
                ?: return null to "LineBookmarkProvider not found among ${providers.map { it.javaClass.name }}"
            val m = provider.javaClass.getMethod("createBookmark", VirtualFile::class.java, Int::class.javaPrimitiveType)
            val bm = m.invoke(provider, vf, (line - 1).coerceAtLeast(0)) as? Bookmark
            bm to if (bm == null) "provider returned null" else ""
        } catch (e: Throwable) {
            val c = e.cause ?: e
            null to "${c.javaClass.name}: ${c.message}"
        }
    }
    @McpTool(name = "open_at_line")
    @McpDescription("Opens a file in the editor and moves the caret to the given 1-based line and column. filePath may be absolute or relative to the project root. projectPath selects the target project when several are open; if omitted and several are open, returns the open project list as an error.")
    fun open_at_line(filePath: String, line: Int, column: Int? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
        val descriptor = OpenFileDescriptor(project, vf, (line - 1).coerceAtLeast(0), ((column ?: 1) - 1).coerceAtLeast(0))
        FileEditorManager.getInstance(project).openTextEditor(descriptor, true)
        "opened ${vf.path} at $line:${column ?: 1}"
    }

    @McpTool(name = "bookmark_add")
    @McpDescription("Adds a line bookmark to the named bookmark list (group), creating the list if needed. Visible in Rider's Bookmarks tool window. line is 1-based.")
    fun bookmark_add(listName: String, filePath: String, line: Int, description: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
        val manager = BookmarksManager.getInstance(project) ?: return@onEdt "bookmarks not available"
        val group = manager.getGroup(listName) ?: manager.addGroup(listName, false) ?: return@onEdt "could not create bookmark list: $listName"
        val (bookmark, why) = createLineBookmark(project, vf, line)
        if (bookmark == null) return@onEdt "could not create bookmark for ${vf.path}:$line ($why)"
        val added = group.add(bookmark, BookmarkType.DEFAULT, description?.ifBlank { null })
        if (!added && !description.isNullOrBlank()) group.setDescription(bookmark, description ?: "")
        "bookmark ${if (added) "added" else "already exists"} in list '$listName': ${vf.path}:$line"
    }

    @McpTool(name = "bookmark_remove")
    @McpDescription("Removes the line bookmark at filePath:line from the named list. Empty listName searches all lists. line is 1-based.")
    fun bookmark_remove(listName: String? = null, filePath: String, line: Int, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val (group, bookmark) = findBookmark(project, listName ?: "", filePath, line)
            ?: return@onEdt "bookmark not found: $filePath:$line"
        group.remove(bookmark)
        "bookmark removed from list '${group.name}': $filePath:$line"
    }

    @McpTool(name = "bookmark_update")
    @McpDescription("Updates a bookmark's description, and optionally moves it to newLine (1-based, 0 = keep). Identified by listName + filePath + line.")
    fun bookmark_update(listName: String, filePath: String, line: Int, description: String? = null, newLine: Int? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val (group, bookmark) = findBookmark(project, listName ?: "", filePath, line)
            ?: return@onEdt "bookmark not found: $filePath:$line"
        if (newLine != null && newLine > 0 && newLine != line) {
            val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
            val manager = BookmarksManager.getInstance(project) ?: return@onEdt "bookmarks not available"
            group.remove(bookmark)
            val (moved, why) = createLineBookmark(project, vf, newLine)
            if (moved == null) return@onEdt "could not create bookmark at $filePath:$newLine ($why)"
            group.add(moved, BookmarkType.DEFAULT, description?.ifBlank { null })
            "bookmark moved to $filePath:$newLine in list '${group.name}'"
        } else {
            group.setDescription(bookmark, description ?: "")
            "bookmark description updated in list '${group.name}': $filePath:$line"
        }
    }

    @McpTool(name = "bookmark_list")
    @McpDescription("Lists bookmark lists (groups) and their bookmarks with file, 1-based line and description. Empty listName lists all.")
    fun bookmark_list(listName: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val manager = BookmarksManager.getInstance(project) ?: return@onEdt "bookmarks not available"
        val groups = if (listName.isNullOrBlank()) manager.groups.filterNotNull() else listOfNotNull(manager.getGroup(listName ?: ""))
        if (groups.isEmpty()) return@onEdt "no bookmark lists"
        groups.joinToString("\n") { group ->
            val items = group.getBookmarks().joinToString("\n") { b ->
                "  ${bookmarkPath(b)}:${bookmarkLine(b)} ${group.getDescription(b) ?: ""}".trimEnd()
            }
            "list '${group.name}' (${group.getBookmarks().size})\n$items"
        }
    }

    @McpTool(name = "bookmark_list_remove")
    @McpDescription("Removes an entire bookmark list (group) by name, including its bookmarks.")
    fun bookmark_list_remove(listName: String, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val manager = BookmarksManager.getInstance(project) ?: return@onEdt "bookmarks not available"
        val group = manager.getGroup(listName) ?: return@onEdt "bookmark list not found: $listName"
        group.remove()
        "bookmark list removed: $listName"
    }

    @McpTool(name = "breakpoint_add")
    @McpDescription("Adds a line breakpoint at filePath:line (1-based), choosing the breakpoint type that can be placed there.")
    fun breakpoint_add(filePath: String, line: Int, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val existing = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
        if (existing != null) return@onEdt "breakpoint already exists: ${vf.path}:$line"
        val types = XBreakpointType.EXTENSION_POINT_NAME.extensionList
            .filterIsInstance<XLineBreakpointType<*>>()
        val type = types.firstOrNull { it.canPutAt(vf, line - 1, project) }
            ?: return@onEdt "no breakpoint type can be placed at ${vf.path}:$line"
        @Suppress("UNCHECKED_CAST")
        val typed = type as XLineBreakpointType<XBreakpointProperties<*>>
        val props = typed.createBreakpointProperties(vf, line - 1)
        manager.addLineBreakpoint(typed, vf.url, line - 1, props)
        "breakpoint added: ${vf.path}:$line (type ${type.id})"
    }

    @McpTool(name = "breakpoint_remove")
    @McpDescription("Removes the line breakpoint at filePath:line (1-based).")
    fun breakpoint_remove(filePath: String, line: Int, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val target = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
            ?: return@onEdt "breakpoint not found: $filePath:$line"
        manager.removeBreakpoint(target)
        "breakpoint removed: ${vf.path}:$line"
    }

    @McpTool(name = "breakpoint_list")
    @McpDescription("Lists all breakpoints with file, 1-based line, enabled state and type.")
    fun breakpoint_list(projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        if (manager.allBreakpoints.isEmpty()) return@onEdt "no breakpoints"
        manager.allBreakpoints.joinToString("\n") { bp ->
            if (bp is XLineBreakpoint<*>) "${bp.presentableFilePath}:${bp.line + 1} enabled=${bp.isEnabled} type=${bp.type.id}"
            else "${bp.type.id} enabled=${bp.isEnabled} ${bp.sourcePosition}"
        }
    }

    @McpTool(name = "breakpoint_set_enabled")
    @McpDescription("Enables or disables the line breakpoint at filePath:line (1-based) without removing it.")
    fun breakpoint_set_enabled(filePath: String, line: Int, enabled: Boolean, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(projectPath ?: ""); if (project == null) return@onEdt err
        val vf = resolve(project, filePath) ?: return@onEdt "file not found: $filePath"
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val target = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
            ?: return@onEdt "breakpoint not found: $filePath:$line"
        target.isEnabled = enabled
        "breakpoint ${if (enabled) "enabled" else "disabled"}: ${vf.path}:$line"
    }
}

