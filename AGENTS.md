# AGENTS.md

[한국어](AGENTS.ko.md)

> This project was built 100% by AI.

## Starting from this document alone

This repository is the JetBrains Rider plugin `rider-mcp-bridge`.
It adds MCP tools that Rider's built-in **MCP Server** plugin (`com.intellij.mcpServer`) does not provide.
It also provides a relay proxy so an MCP client on another machine can reach Rider.
User-facing explanation and the tool list are in [README.md](README.md).
This document records the structure and verification procedure so an agent can continue
without prior conversation or memory.

It assumes three tool layers.

1. Built-in MCP Server (`com.intellij.mcpServer`) — the server itself and the basic tools
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider-specific `rider_*` tools
3. rider-mcp-bridge (this plugin) — relay proxy and additional tools

On this PC the local path is `C:\Users\Muse\Desktop\Muse Work\Rider\rider-mcp-bridge`.
The GitHub repository is [ChewyTofu/rider-mcp-bridge](https://github.com/ChewyTofu/rider-mcp-bridge).
On another PC, check the actual local path again.
Do not hardcode paths in code or configuration.

Follow the common documentation rules in
[muse-local-setup-log AGENTS.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.md).
Locally, the same document is at `../../muse-local-setup-log/AGENTS.md`.
The minimum rules below cover the case where the common document is unreachable.
If the common document and these minimum rules differ, follow the common document.

- The Korean document is the source.
  Tidy the Korean first, then match the English document to the same content.
- Korean and English documents link to each other at the top.
- Related Markdown documents carry the line `> This project was built 100% by AI.`
- Wrap lines after a sentence ends.
- Do not break a long sentence in the middle.
  Split it into separate sentences instead.
- Do not hardcode values such as paths, ports, and addresses.
- Fetch the real value, or use a default the user can change.
- Generated and topic documents go in `GenDocs/`.
  Troubleshooting documents go in `GenDocs/troubleshooting/`.
- Register each new Markdown document in the README links and in `rider-mcp-bridge-Docs.slnx`.
- In the `.slnx`, register a document under the folder matching its real path.
- Repository-root documents may go under `/Solution Items/`.
- `GenDocs/` documents go under `/GenDocs/`.
- Never put secret values in documents, chat, or logs.
- The user pushes after checking.
  The agent does not push.

## Structure

| Path | Role |
| --- | --- |
| `README.ko.md` / `README.md` | User-facing explanation, tool list, connection procedure. Korean is the source |
| `AGENTS.ko.md` / `AGENTS.md` | Agent-facing structure, working boundary, verification checklist. Korean is the source |
| `GenDocs/verification.ko.md` / `GenDocs/verification.md` | Build, install, and runtime verification procedure and troubleshooting table |
| `rider-mcp-bridge-Docs.slnx` | Empty documentation solution. Markdown files are registered explicitly |
| `build.gradle.kts` | Plugin version, Kotlin and IntelliJ Platform build settings |
| `gradle.properties` | Target Rider version, build-number range, `riderHome` |
| `settings.gradle.kts` | Root project name |
| `src/main/resources/META-INF/plugin.xml` | Plugin ID, dependencies, extension registration |
| `src/main/kotlin/local/mcpbridge/` | All plugin source |
| `tools/wait_build_notify.py` | Old build-notification file waiter. See the notes below |

Each source file has this role.

| File | Role |
| --- | --- |
| `BridgeInstance.kt` | Instance identifier. Windows account name plus an 8-character Rider profile path hash |
| `BridgeSettings.kt` | Application-level settings. Stores only the signal folder `signalDir` |
| `BuildDiagnosticsStore.kt` | Latest build diagnostics JSON per project |
| `BatchToolset.kt` | `batch_call` tool. Runs only tools exposed in the session, in order, and returns all results together. Stops at the failed step by default; continuing requires explicitly passing `stopOnError=false`. A per-step `expect` mismatch also counts as failure. `timeoutSeconds` limits the whole batch, not each step; on expiry the step is cancelled and descendant processes of Rider started during that step are killed before the result is returned, and in-process work that ignores cancellation is reported with `stillRunning=true` Internal objects such as the session tool list may have non-public implementation classes (e.g. `StateFlowImpl`), so reflective calls must go through methods declared on a public interface or supertype; calling a public method on the implementation class directly throws `IllegalAccessException`. |
| `BuildDiagnosticsToolset.kt` | `get_build_diagnostics`, `proxy_start`, `proxy_stop`, `proxy_status` tools |
| `BuildNotifyListener.kt` | Subscribes to Rider build sessions and collects diagnostic events |
| `BuildNotifyStartup.kt` | Starts the signal watcher when a project opens |
| `BuildNotifyToolWindow.kt` | **MCP Bridge** tool window. Relay port and Signal folder inputs |
| `EditorToolset.kt` | `open_at_line`, bookmark, and breakpoint tools |
| `McpProxy.kt` | Relay proxy. Reads the internal MCP endpoint from Rider and forwards requests |
| `NotifyWriter.kt` | Builds the diagnostics JSON and puts it in `BuildDiagnosticsStore` |
| `ProxySignalWatcher.kt` | Watches signal files every second and writes the instance state file |
| `SolutionConfigurationToolset.kt` | `list_solution_configurations`, `set_solution_configuration` tools. Reads and switches the active configuration/platform through Rider's internal `SolutionConfigurationManager` |
| `RunConfigurationToolset.kt` | `list_run_configurations`, `select_run_configuration` tools. Reads and switches the selected run configuration through `RunManager` (does not execute it) |

## Concepts to keep separate

- A Windows account and the agent are different things.
  Rider MCP tools run with the permissions of the Windows account that launched Rider.
- A Rider instance and a project inside it are different things.
  The proxy and the signal and state files are one per instance.
  Build diagnostics and editor tools are separated per project.
- A signal file and a state file are different things.
  A signal file is a start or stop command.
  A state file holds discovery information and the current port.
- A header and a tool argument are different things.
  Built-in tools select the project per request with the `IJ_MCP_SERVER_PROJECT_PATH` header.
  This plugin's tools select the project with the `projectPath` argument.
- A client configuration attaching the header automatically does not make a project the default.
  Do not describe it that way.
- Built, installed, running, and verified are different states.
  A successful build alone does not mean the new version is installed.
  Do not broaden a result checked in one instance or project to the other.

## How it works

When a project opens, `BuildNotifyStartup` starts the signal watcher.
The watcher checks the signal folder every second.
If the signal folder is empty or `auto`, it watches every open project folder.
If a path is set, it watches only that folder.
Input in the tool window applies immediately.
There is no Save button.

The instance identifier has the form `<windows-account>-<profile hash>`.
The profile hash is the first 8 characters of the SHA-256 of the Rider config folder path.
The file names are as follows.

- `rider-mcp-bridge-<instance>-start.signal` — start signal for this instance's proxy
- `rider-mcp-bridge-<instance>-stop.signal` — stop signal for this instance's proxy
- `rider-mcp-bridge-<instance>.txt` — this instance's state file

The state file contains `port=`, `instance=`, `account=`, `pid=`, `target=`, `config=`,
`startSignal=`, `stopSignal=`, and `project=` lines.
While the proxy is off, it remains as `port=stopped`.
On normal Rider exit, the instance deletes its own state file.
Filter leftovers from a force-killed Rider by checking whether `pid=` is alive.

The legacy signal names without an identifier, `rider-mcp-bridge-start.signal` and
`rider-mcp-bridge-stop.signal`, are still consumed.
If a signal file contains an `instance=<id>` line, only that instance claims it.
Use the identifier-bearing names for new work.

For every incoming request, the relay proxy asks the Rider MCP Server plugin
for the current internal endpoint.
If that endpoint cannot be read, the proxy returns `502` instead of guessing
a port that might belong to another instance.
Because Rider rejects non-localhost values, the proxy does not forward Host,
and it rewrites Origin and Referer to the target endpoint.
An empty Relay port is assigned automatically.
There is no input field for the internal MCP port.

Build diagnostics are stored per project.
`get_build_diagnostics(projectPath)` returns the latest diagnostics for that project.
Omitting `projectPath` returns the most recent diagnostics.
If `projectPath` is omitted while several projects are open, editor tools return
the open project list as an error instead of guessing.
All line numbers are 1-based.

## Working boundary

- The safety boundary is the restricted Windows account.
  In real use, run both Rider and the MCP servers under the restricted account.
  In a Rider launched under the human account, the restricted account's ACL
  does not block file edits.
- Rider settings and plugins are separate per Windows account.
  Changing accounts means installing the plugin and enabling MCP Server
  again in that profile.
- Keeping **brave mode** off is recommended.
  Then a confirmation dialog appears before terminal commands
  and run configurations execute.
- Never hardcode the Relay port or the internal MCP endpoint.
  Fetch the real values from the instance state file and from Rider.
- Internal APIs can break when the Rider version changes.
  Check in particular the `McpServerConnectionAddressProvider` reflection,
  the `LineBookmarkProvider` reflection,
  `loadBuildEvent` and `prepareSerializers`,
  and the `events.bin` format in the build event storage.
- Tool description strings are also documentation.
  When behavior changes, update the `@McpDescription` strings in code
  and the README together.
- Bump the plugin version on every build.
  Change `version` in `build.gradle.kts`.
  The version written in the source `plugin.xml` is overwritten
  by the Gradle version in the build artifact.
  Do not judge the installed version from the source `plugin.xml` alone.
- The user pushes after checking.
  The agent stops at committing and does not push.
- The restricted account may have no git identity (`user.name`, `user.email`) configured.
  Check with `git var GIT_AUTHOR_IDENT` before committing.
  The existing commit author is `Muse <Muse@local>`.
- Before a recursive delete, list the exact target path first.
  Keep the work under git tracking.

## Build and install

This repository has no Gradle wrapper.
The `gradle` command must be on PATH, or the Gradle executable path must be known.
On this PC, Gradle is at `C:\Tools\gradle\bin\gradle.bat`
and the JDK is at `C:\Tools\jdk`.
On another PC, check the actual locations.
The Java and Kotlin target is 25.

Match `platformVersion`, `pluginSinceBuild`, and `pluginUntilBuild`
in `gradle.properties` to the installed Rider version.
Check the Rider version under *Help | About*.
`riderHome` is the Rider installation folder,
filled in only when internal API classes cannot be found.
Its current value is this PC's installation path,
so it must be changed on another PC.

The build command is as follows.

```text
gradle buildPlugin
```

The artifact is `build/distributions/rider-mcp-bridge-<version>.zip`.
Install it in the target account's Rider
via *Settings | Plugins | Install Plugin from Disk*.
Restart Rider after installing.
Enable MCP Server under *Settings | AI | MCP Server*.
The plugin becomes active only once a project is open.
Follow [GenDocs/verification.md](GenDocs/verification.md) for the detailed procedure.

## Verification checklist

Before changing:

- [ ] Checked with `git status` whether the working tree is clean
      and whose existing changes they are.
- [ ] Decided which side changes: the plugin, the agent side, or the docs.
- [ ] Named the target Windows account, Rider instance, and project.
- [ ] Verified tool names, argument names, and menu items
      from code or the tool list, not from memory.

Documentation changes:

- [ ] Edited the Korean source first and matched the English document
      to the same structure.
- [ ] Checked that relative links and `.slnx` paths actually exist.
- [ ] Registered each new Markdown document in the README links
      and under its real folder in the `.slnx`.
- [ ] Searched all documents for leftover old file names,
      old ports, and old argument names.
- [ ] Did not treat an empty result from `lint_files` or similar
      as proof that Markdown checking is done.

Code changes and build:

- [ ] Bumped the version in `build.gradle.kts`.
- [ ] `gradle buildPlugin` succeeded.
- [ ] Checked that `META-INF/plugin.xml` inside the jar in the artifact zip
      shows the new version.
- [ ] Searched code and documents for newly introduced hardcoded
      paths, ports, and addresses.

Install and runtime:

- [ ] Installed the new zip in the target account's Rider and restarted Rider.
- [ ] Opened a project and checked the instance identifier
      in the **MCP Bridge** tool window.
- [ ] Checked that the state file's `account=`, `pid=`, and `project=`
      match the target instance.
- [ ] Started the proxy with the start signal file
      and checked that the state file's `port=` became a number.
- [ ] Checked that this plugin's tools appear in the tool list.
- [ ] Stopped the proxy with the stop signal file
      and checked that the state file became `port=stopped`.

Feature scope:

- [ ] With two projects, checked build diagnostics separately per project.
- [ ] With two or more Rider instances, checked that signal and state files
      stay separate per instance.
- [ ] Checked editor tools both with `projectPath` given and omitted.
- [ ] Removed bookmark and breakpoint test traces.
- [ ] Reported the verified scope and the unverified scope separately.

## Known stale items and cautions

- The old built-in argument name `rootFolder`
  was not found in the current built-in tools.
  Use it only when it actually appears in the tool list.
  Project selection is based on the `IJ_MCP_SERVER_PROJECT_PATH` header.
- `tools/wait_build_notify.py` waits for `.build-notify.json` to change.
  The current `NotifyWriter` does not write that file.
  It only puts diagnostics into the store.
  The old file-writing code remains uncalled.
  Do not wait for build completion with this script alone.
  Check build diagnostics with the `get_build_diagnostics` tool.
- The in-code description of `proxy_stop` says it deletes the port file.
  The actual behavior rewrites the state file as `port=stopped`.
  Fixing that description string goes together with a version bump,
  a rebuild, and a reinstall.
- `StartMcpProxyAction` and `StopMcpProxyAction` in `McpProxy.kt`
  are not registered in `plugin.xml`.
  Do not assume they work as menu actions.
- The source `plugin.xml` version can differ from the `build.gradle.kts` version.
  Judge the installed version from the `plugin.xml` inside the build artifact.
- `proxy_stop()` disconnects the agent's own MCP connection.
  Use the start signal file to start it again.
- Keep Rider UI terms in English in Korean documents, such as tool window.
- Show calling conventions by example.
