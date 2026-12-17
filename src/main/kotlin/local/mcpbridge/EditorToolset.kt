package local.mcpbridge
import com.intellij.ide.bookmark.Bookmark
import com.intellij.ide.bookmark.BookmarkType
import com.intellij.ide.bookmark.BookmarksManager
import com.intellij.ide.bookmark.FileBookmark
import com.intellij.ide.bookmark.LineBookmark
import com.intellij.mcpserver.McpExpectedError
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
        val groups = if (listName.isNullOrBlank()) manager.groups.filterNotNull() else listOfNotNull(manager.getGroup(listName))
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
    @McpDescription("Opens a file in the editor, focuses it, and moves the caret to the given 1-based line and column (column defaults to 1; values below 1 are treated as 1). Example: open_at_line(filePath='README.md', line=10, column=1). filePath may be absolute or relative to the project root. Returns 'opened <path> at <line>:<column>', or an MCP error when the project or file is not found. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun open_at_line(filePath: String, line: Int, column: Int? = null, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
        val descriptor = OpenFileDescriptor(project, vf, (line - 1).coerceAtLeast(0), ((column ?: 1) - 1).coerceAtLeast(0))
        FileEditorManager.getInstance(project).openTextEditor(descriptor, true)
        "opened ${vf.path} at $line:${column ?: 1}"
    }
    @McpTool(name = "bookmark_add")
    @McpDescription("Adds a line bookmark to the named bookmark list (group), creating the list if needed; visible in Rider's Bookmarks tool window. Example: bookmark_add(listName='review', filePath='src/Main.kt', line=10, description='check this'). line is 1-based. filePath may be absolute or relative to the project root. description is optional; if the bookmark already exists and a non-blank description is given, its description is updated. Returns a confirmation, or an MCP error on failure. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun bookmark_add(listName: String, filePath: String, line: Int, description: String? = null, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
        val manager = BookmarksManager.getInstance(project) ?: throw McpExpectedError("bookmarks not available")
        val group = manager.getGroup(listName) ?: manager.addGroup(listName, false) ?: throw McpExpectedError("could not create bookmark list: $listName")
        val (bookmark, why) = createLineBookmark(project, vf, line)
        if (bookmark == null) throw McpExpectedError("could not create bookmark for ${vf.path}:$line ($why)")
        val added = group.add(bookmark, BookmarkType.DEFAULT, description?.ifBlank { null })
        if (!added && !description.isNullOrBlank()) group.setDescription(bookmark, description)
        "bookmark ${if (added) "added" else "already exists"} in list '$listName': ${vf.path}:$line"
    }
    @McpTool(name = "bookmark_remove")
    @McpDescription("Removes the first matching line bookmark at filePath:line (1-based) from the named list. Example: bookmark_remove(listName='review', filePath='src/Main.kt', line=10). Omit listName or pass an empty string to search all lists. filePath may be absolute or relative to the project root. Returns a confirmation naming the list it was removed from, or an MCP error on failure. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun bookmark_remove(listName: String? = null, filePath: String, line: Int, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val (group, bookmark) = findBookmark(project, listName ?: "", filePath, line)
            ?: throw McpExpectedError("bookmark not found: $filePath:$line")
        group.remove(bookmark)
        "bookmark removed from list '${group.name}': $filePath:$line"
    }
    @McpTool(name = "bookmark_update")
    @McpDescription("Updates the bookmark identified by listName + filePath + line (1-based), and optionally moves it to newLine. Example: bookmark_update(listName='review', filePath='src/Main.kt', line=10, description='new note', newLine=12). Omitting description or passing a blank one clears the description, including when moving. Omit newLine or pass 0 or a negative value to keep the line. filePath may be absolute or relative to the project root. When moving, the new bookmark is created and added before the old one is removed, so a creation failure keeps the old bookmark. Returns a confirmation, or an MCP error on failure. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun bookmark_update(listName: String, filePath: String, line: Int, description: String? = null, newLine: Int? = null, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val (group, bookmark) = findBookmark(project, listName, filePath, line)
            ?: throw McpExpectedError("bookmark not found: $filePath:$line")
        if (newLine != null && newLine > 0 && newLine != line) {
            val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
            // 새 북마크를 먼저 만들고 추가한 뒤에만 옛 북마크를 지운다.
            // 생성이 실패하면 옛 북마크가 그대로 남는다.
            val (moved, why) = createLineBookmark(project, vf, newLine)
            if (moved == null) throw McpExpectedError("could not create bookmark at $filePath:$newLine ($why); the old bookmark was kept")
            val added = group.add(moved, BookmarkType.DEFAULT, description?.ifBlank { null })
            if (!added && !description.isNullOrBlank()) group.setDescription(moved, description)
            group.remove(bookmark)
            "bookmark moved to $filePath:$newLine in list '${group.name}'"
        } else {
            group.setDescription(bookmark, description ?: "")
            "bookmark description updated in list '${group.name}': $filePath:$line"
        }
    }
    @McpTool(name = "bookmark_list")
    @McpDescription("Lists bookmark lists (groups) and their bookmarks as text: list name and count, then file, 1-based line, and description per bookmark. Example: bookmark_list(listName='review'). Omit listName or pass an empty string to list all lists; an unknown listName returns 'no bookmark lists'. Non-line bookmarks show line -1. Errors are MCP errors. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun bookmark_list(listName: String? = null, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val manager = BookmarksManager.getInstance(project) ?: throw McpExpectedError("bookmarks not available")
        val groups = if (listName.isNullOrBlank()) manager.groups.filterNotNull() else listOfNotNull(manager.getGroup(listName))
        if (groups.isEmpty()) return@onEdt "no bookmark lists"
        groups.joinToString("\n") { group ->
            val items = group.getBookmarks().joinToString("\n") { b ->
                "  ${bookmarkPath(b)}:${bookmarkLine(b)} ${group.getDescription(b) ?: ""}".trimEnd()
            }
            "list '${group.name}' (${group.getBookmarks().size})\n$items"
        }
    }
    @McpTool(name = "bookmark_list_remove")
    @McpDescription("Removes an entire bookmark list (group) by name, including all its bookmarks; this cannot be undone through this tool. Example: bookmark_list_remove(listName='review'). Returns a confirmation, or an MCP error when the list or project is not found. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun bookmark_list_remove(listName: String, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val manager = BookmarksManager.getInstance(project) ?: throw McpExpectedError("bookmarks not available")
        val group = manager.getGroup(listName) ?: throw McpExpectedError("bookmark list not found: $listName")
        group.remove()
        "bookmark list removed: $listName"
    }
    @McpTool(name = "breakpoint_add")
    @McpDescription("Adds a line breakpoint at filePath:line (1-based), choosing the first breakpoint type that can be placed there. Example: breakpoint_add(filePath='src/Main.kt', line=10). filePath may be absolute or relative to the project root. If a line breakpoint already exists there, returns that instead of adding another. Returns a confirmation with the breakpoint type, or an MCP error on failure. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun breakpoint_add(filePath: String, line: Int, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val existing = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
        if (existing != null) return@onEdt "breakpoint already exists: ${vf.path}:$line"
        val types = XBreakpointType.EXTENSION_POINT_NAME.extensionList
            .filterIsInstance<XLineBreakpointType<*>>()
        val type = types.firstOrNull { it.canPutAt(vf, line - 1, project) }
            ?: throw McpExpectedError("no breakpoint type can be placed at ${vf.path}:$line")
        @Suppress("UNCHECKED_CAST")
        val typed = type as XLineBreakpointType<XBreakpointProperties<*>>
        val props = typed.createBreakpointProperties(vf, line - 1)
        manager.addLineBreakpoint(typed, vf.url, line - 1, props)
        "breakpoint added: ${vf.path}:$line (type ${type.id})"
    }
    @McpTool(name = "breakpoint_remove")
    @McpDescription("Removes the line breakpoint at filePath:line (1-based). Example: breakpoint_remove(filePath='src/Main.kt', line=10). filePath may be absolute or relative to the project root. Returns a confirmation, or an MCP error when no such breakpoint, file, or project is found. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun breakpoint_remove(filePath: String, line: Int, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val target = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
            ?: throw McpExpectedError("breakpoint not found: $filePath:$line")
        manager.removeBreakpoint(target)
        "breakpoint removed: ${vf.path}:$line"
    }
    @McpTool(name = "breakpoint_list")
    @McpDescription("Lists all breakpoints as text, one per line: line breakpoints as file, 1-based line, enabled state, and type; other breakpoint kinds in a shorter type/enabled/source form. Example: breakpoint_list(). Returns 'no breakpoints' when there are none; errors are MCP errors. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun breakpoint_list(targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        if (manager.allBreakpoints.isEmpty()) return@onEdt "no breakpoints"
        manager.allBreakpoints.joinToString("\n") { bp ->
            if (bp is XLineBreakpoint<*>) "${bp.presentableFilePath}:${bp.line + 1} enabled=${bp.isEnabled} type=${bp.type.id}"
            else "${bp.type.id} enabled=${bp.isEnabled} ${bp.sourcePosition}"
        }
    }
    @McpTool(name = "breakpoint_set_enabled")
    @McpDescription("Enables (enabled=true) or disables (enabled=false) the line breakpoint at filePath:line (1-based) without removing it. Example: breakpoint_set_enabled(filePath='src/Main.kt', line=10, enabled=false). filePath may be absolute or relative to the project root. Returns a confirmation, or an MCP error on failure. targetProjectPath selects the target project when several are open (example targetProjectPath='C:/path/to/project'); it matches an open project's base path (slash direction, case, and trailing slash ignored) or project name. The legacy projectPath argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served inputSchema when the project is already known, so prefer targetProjectPath. Omit both only when one project is open; with several open, omitting them returns an MCP error listing the open projects, and the MCP routing rootFolder argument or IJ_MCP_SERVER_PROJECT_PATH header may also be required.")
    fun breakpoint_set_enabled(filePath: String, line: Int, enabled: Boolean, targetProjectPath: String? = null, projectPath: String? = null): String = onEdt {
        val (project, err) = resolveProject(targetProjectPath ?: projectPath ?: ""); if (project == null) throw McpExpectedError(err)
        val vf = resolve(project, filePath) ?: throw McpExpectedError("file not found: $filePath")
        val manager = XDebuggerManager.getInstance(project).breakpointManager
        val target = manager.allBreakpoints.filterIsInstance<XLineBreakpoint<*>>()
            .firstOrNull { it.fileUrl == vf.url && it.line == line - 1 }
            ?: throw McpExpectedError("breakpoint not found: $filePath:$line")
        target.isEnabled = enabled
        "breakpoint ${if (enabled) "enabled" else "disabled"}: ${vf.path}:$line"
    }
}
