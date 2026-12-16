# AGENTS.md

[한국어](AGENTS.ko.md)

> This project was built 100% by AI.

> Audience: this document is for agents.

## Starting from this document alone

This repository is the JetBrains Rider plugin `rider-mcp-bridge`.
It adds MCP tools that Rider's built-in **MCP Server** plugin (`com.intellij.mcpServer`) does not provide.
It also provides a relay proxy so an MCP client on another machine can reach Rider.
User-facing explanation and the tool list are in [README.md](README.md).
This document records the structure and verification procedure so an agent can continue without prior conversation or memory.

It assumes three tool layers.

1. Built-in MCP Server (`com.intellij.mcpServer`) — the server itself and the basic tools
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider-specific `rider_*` tools
3. rider-mcp-bridge (this plugin) — relay proxy and additional tools

On this PC the local path is `C:\Users\Muse\Desktop\Muse Work\Rider\rider-mcp-bridge`.
The GitHub repository is [ChewyTofu/rider-mcp-bridge](https://github.com/ChewyTofu/rider-mcp-bridge).
On another PC, check the actual local path again.
Do not hardcode paths in code or configuration.

The entry point for the common rules is [muse-local-setup-log AGENTS.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.md).
Follow its reading order for the work rules and this document.
That entry point defines the rule hierarchy, the common documentation rules, and the common git rules.
Below are only this repository's own rules, structure, and working boundary.
Do not copy the common rules into this document.

## Structure

| Path                                                                         | Role                                                                           |
|------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| `README.ko.md` / `README.md`                                                 | User-facing explanation, tool list, connection procedure. Korean is the source |
| `AGENTS.ko.md` / `AGENTS.md`                                                 | Agent-facing structure and working boundary. Korean is the source              |
| `GenDocs/verification.ko.md` / `GenDocs/verification.md`                     | Verification procedure and result interpretation                               |
| `GenDocs/verification-checklist.ko.md` / `GenDocs/verification-checklist.md` | Pre-commit check items only                                                    |
| `GenDocs/troubleshooting/rider-mcp-bridge.ko.md` / `.md`                     | Causes and workarounds for verified symptoms                                   |
| `rider-mcp-bridge-Docs.slnx`                                                 | Empty documentation solution. Markdown files are registered explicitly         |
| `build.gradle.kts`                                                           | Plugin version, Kotlin and IntelliJ Platform build settings                    |
| `gradle.properties`                                                          | Target Rider version, build-number range, `riderHome`                          |
| `settings.gradle.kts`                                                        | Root project name                                                              |
| `src/main/resources/META-INF/plugin.xml`                                     | Plugin ID, dependencies, extension registration                                |
| `src/main/kotlin/local/mcpbridge/`                                           | All plugin source                                                              |
| `tools/wait_build_notify.py`                                                 | Old build-notification file waiter. See the notes below                        |

Each source file has this role.

| File                              | Role                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
|-----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `McpCallLog.kt`                   | MCP call log bus. Same format and colors as the Windows-MCP console (magenta `[batch #id]`, cyan `[tool]`, dim timestamp, bold `>>`/`OK`/`FAIL`/`WARN`). Separated per project, keeps the latest 500 lines per project in memory, and delimits arguments as `key="value"` joined by ` \| `. Single calls are logged by `McpProxy`, so built-in tools are included; direct internal-port calls are not                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `BatchToolset.kt`                 | `batch_call` tool. Runs only tools exposed in the session, in order, and returns all results together. Stops at the failed step by default; continuing requires explicitly passing `stopOnError=false`. A per-step `expect` mismatch also counts as failure. `timeoutSeconds` limits the whole batch, not each step; on expiry the step is canceled and descendant processes of Rider started during that step are killed before the result is returned, and in-process work that ignores cancellation is reported with `stillRunning=true`. Internal objects such as the session tool list may have non-public implementation classes (e.g. `StateFlowImpl`), so reflective calls must go through methods declared on a public interface or supertype; calling a public method on the implementation class directly throws `IllegalAccessException`. |
| `BridgeInstance.kt`               | Instance identifier. Windows account name plus an 8-character Rider profile path hash                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `BridgeSettings.kt`               | Application-level settings. Stores only the signal folder `signalDir`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `BuildDiagnosticsStore.kt`        | Latest build diagnostics JSON per project                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `BuildDiagnosticsToolset.kt`      | `get_build_diagnostics`, `proxy_start`, `proxy_stop`, `proxy_status` tools                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `BuildNotifyListener.kt`          | Subscribes to Rider build sessions and collects diagnostic events                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `BuildNotifyStartup.kt`           | Starts the signal watcher when a project opens                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| `BuildNotifyToolWindow.kt`        | **MCP Bridge** tool window. Relay port and Signal folder inputs, with a large separate `MCP Log` tab (single calls and `batch_call` steps, Clear empties only that project)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `EditorToolset.kt`                | `open_at_line`, bookmark, and breakpoint tools                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| `McpProxy.kt`                     | Relay proxy. Reads the internal MCP endpoint from Rider, forwards requests, and logs single `tools/call` calls (built-in tools included) start/completion/failure to `McpCallLog`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `NotifyWriter.kt`                 | Builds the diagnostics JSON and puts it in `BuildDiagnosticsStore`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `ProxySignalWatcher.kt`           | Watches signal files every second and writes the instance state file                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `RunConfigurationToolset.kt`      | `list_run_configurations`, `select_run_configuration` tools. Reads and switches the selected run configuration through `RunManager` (does not execute it)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `SolutionConfigurationToolset.kt` | `list_solution_configurations`, `set_solution_configuration` tools. Reads and switches the active configuration/platform through Rider's internal `SolutionConfigurationManager`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |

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

The state file contains `port=`, `instance=`, `account=`, `pid=`, `target=`, `config=`, `startSignal=`, `stopSignal=`, and `project=` lines.
While the proxy is off, it remains as `port=stopped`.
On normal Rider exit, the instance deletes its own state file.
Filter leftovers from a force-killed Rider by checking whether `pid=` is alive.

The legacy signal names without an identifier, `rider-mcp-bridge-start.signal` and `rider-mcp-bridge-stop.signal`, are still consumed.
If a signal file contains an `instance=<id>` line, only that instance claims it.
Use the identifier-bearing names for new work.

For every incoming request, the relay proxy asks the Rider MCP Server plugin for the current internal endpoint.
If that endpoint cannot be read, the proxy returns `502` instead of guessing a port that might belong to another instance.
Because Rider rejects non-localhost values, the proxy does not forward Host, and it rewrites Origin and Referer to the target endpoint.
An empty Relay port is assigned automatically.
There is no input field for the internal MCP port.

Build diagnostics are stored per project.
`get_build_diagnostics(projectPath)` returns the latest diagnostics for that project.
Omitting `projectPath` returns the most recent diagnostics.
If `projectPath` is omitted while several projects are open, the editor tools and the solution and run configuration tools return the open project list as an error instead of guessing.
With a single open project, they use that project.
All line numbers are 1-based.

The solution configuration tools read and switch the active configuration/platform pair through Rider's internal `SolutionConfigurationManager`.
The built-in `build_solution_start` has no configuration argument, so the active configuration is switched before building.
The run configuration tools read and switch the selected run configuration through `RunManager`, without executing it.
Names match case-insensitively.
An unknown or ambiguous name changes nothing.
Errors from these two tool groups are thrown as `McpExpectedError`, so they come back as error responses.
That keeps both direct calls and `batch_call` step-failure detection correct.

`batch_call` runs only tools present in the current session's exposed tool list, in order.
A tool turned off in Exposed Tools is not in the session list, so a batch call cannot bypass that setting.
An ambiguous short name returns an error asking for the fully qualified name.
Nesting `batch_call` is rejected.
If a step's `arguments` contain `projectPath`, that project is used for that step.
Otherwise, the step inherits the parent call's project.
An `expect` mismatch in `contains`, `notContains`, or `jsonField` with an optional `equals` counts as that step failing.
`timeoutSeconds` must be finite and limits the whole batch.
On expiry, the step is canceled and descendant processes of Rider started during that step are killed before the result is returned.
Killed processes appear in `killedProcesses`.
Surviving processes appear in `survivingProcesses`.
In-process work that ignores cancellation is reported with `stillRunning=true`.

The project for `MCP Log` is decided per call.
For a single call, the `rootFolder` or `projectPath` argument is checked first, then the `IJ_MCP_SERVER_PROJECT_PATH` header.
`batch_call` step logs stay with the parent call's project.
Calls whose project cannot be determined appear in every project's tool window.
One project's `Clear` does not remove those calls.

## Working boundary

- The safety boundary is the restricted Windows account.
  In real use, run both Rider and the MCP servers under the restricted account.
  In a Rider launched under the human account, the restricted account's ACL does not block file edits.
- Rider settings and plugins are separate per Windows account.
  Changing accounts means installing the plugin and enabling MCP Server again in that profile.
- Keeping **brave mode** off is recommended.
  Then a confirmation dialog appears before terminal commands and run configurations execute.
- Never hardcode the Relay port or the internal MCP endpoint.
  Fetch the real values from the instance state file and from Rider.
- Internal APIs can break when the Rider version changes.
  Check in particular the `McpServerConnectionAddressProvider` reflection, the `LineBookmarkProvider` reflection, `loadBuildEvent` and `prepareSerializers`, and the `events.bin` format in the build event storage.
  Also check `SolutionConfigurationManager` and the `McpCallInfo` and session-handler reflection `batch_call` uses to read the session tool list.
- Tool description strings are also documentation.
  When behavior changes, update the `@McpDescription` strings in code and the README together.
- Bump the plugin version on every build.
  Change `version` in `build.gradle.kts`.
  Match the current version written in README ko/en in the same change.
  The version written in the source `plugin.xml` is overwritten by the Gradle version in the build artifact.
  Do not judge the installed version from the source `plugin.xml` alone.
- The user pushes after checking.
  The agent stops at committing and does not push.
- The restricted account may have no git identity (`user.name`, `user.email`) configured.
  Check with `git var GIT_AUTHOR_IDENT` before committing.
  If there is no identity, do not change the global config; pass `-c user.name=...` and `-c user.email=...` on the commit command.
  The recent commit author is `Muse <muse@localhost>`.
- Before a recursive delete, list the exact target path first.
  Keep the work under git tracking.

## Build and install

This repository has no Gradle wrapper.
The `gradle` command must be on PATH, or the Gradle executable path must be known.
On this PC, Gradle is at `C:\Tools\gradle\bin\gradle.bat` and the JDK is at `C:\Tools\jdk`.
On another PC, check the actual locations.
The Java and Kotlin target is 25.

Match `platformVersion`, `pluginSinceBuild`, and `pluginUntilBuild` in `gradle.properties` to the installed Rider version.
Check the Rider version under *Help | About*.
`riderHome` is the Rider installation folder, filled in only when internal API classes cannot be found.
When it is empty, the build downloads the Rider named by `platformVersion`.
Its current value is this PC's installation path, so on another PC change it to the actual path or empty it.

The build command is as follows.

```text
gradle buildPlugin
```

The artifact is `build/distributions/rider-mcp-bridge-<version>.zip`.
Install it in the target account's Rider via *Settings | Plugins | Install Plugin from Disk*.
Restart Rider after installing.
Enable MCP Server under *Settings | AI | MCP Server*.
The plugin becomes active only once a project is open.
Follow [GenDocs/verification.md](GenDocs/verification.md) for the detailed procedure.

## Verification checklist

Follow the [verification checklist](GenDocs/verification-checklist.md) for the detailed items.
Follow [GenDocs/verification.md](GenDocs/verification.md) for the build, install, and runtime procedure.
Follow [GenDocs/troubleshooting/rider-mcp-bridge.md](GenDocs/troubleshooting/rider-mcp-bridge.md) for troubleshooting.

## Known stale items and cautions

- The old built-in argument name `rootFolder` was not found in the current built-in tools.
  Use it only when it actually appears in the tool list.
  Project selection is based on the `IJ_MCP_SERVER_PROJECT_PATH` header.
- `tools/wait_build_notify.py` waits for `.build-notify.json` to change.
  The current `NotifyWriter` does not write that file.
  It only puts diagnostics into the store.
  The old file-writing code remains uncalled.
  Do not wait for build completion with this script alone.
  Check build diagnostics with the `get_build_diagnostics` tool.
- Errors from the editor tools and `get_build_diagnostics` are not error responses.
  The editor tools return an error string.
  Diagnostics return `error` JSON as a normal result.
  So in `batch_call`, such a step can be marked as successful.
  Check the failure directly with an `expect` such as `notContains`.
- `StartMcpProxyAction` and `StopMcpProxyAction` in `McpProxy.kt` are not registered in `plugin.xml`.
  Do not assume they work as menu actions.
- The source `plugin.xml` version can differ from the `build.gradle.kts` version.
  Judge the installed version from the `plugin.xml` inside the build artifact.
- `proxy_stop()` disconnects the agent's own MCP connection.
  Use the start signal file to start it again.
- This plugin's `projectPath` argument may not appear in the tool schema.
  Passing it still worked when checked with `list_solution_configurations` on 2026-12-16.
  Do not conclude the argument does not exist just because the schema omits it.
- A `batch_call` through the relay is also logged as a single `[tool]` call.
  That line's project may be inferred from the first step's arguments, while the `[batch]` step lines stay with the parent call's project.
  If the two projects differ, one batch's log can appear split.
- Keep Rider UI terms in English in Korean documents, such as tool window.
- Show calling conventions by example.
