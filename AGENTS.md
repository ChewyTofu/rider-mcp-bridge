<!-- h:a9c986 -->
# AGENTS.md

[한국어](AGENTS.ko.md)

> This project was built 100% by AI.

> Audience: this document is for agents.

<!-- h:a0844d -->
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

The local root location on this PC follows the dated verified value in the [repository locations table in muse-local-setup-log AGENTS.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.md#repository-locations).
Do not copy the root absolute path into this document.
The GitHub repository is [ChewyTofu/rider-mcp-bridge](https://github.com/ChewyTofu/rider-mcp-bridge).
On another PC, check the actual local path again.
Do not hardcode paths in code or configuration.

The entry point for the common rules is [muse-local-setup-log AGENTS.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.md).
Follow its reading order for the work rules and this document.
That entry point defines the rule hierarchy, the common documentation rules, and the common git rules.
Below are only this repository's own rules, structure, and working boundary.
Do not copy the common rules into this document.

<!-- h:6dc938 -->
## Structure

| Path                                                                         | Role                                                                           |
|------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| `README.ko.md` / `README.md`                                                 | User-facing explanation, tool list, connection procedure. Korean is the source |
| `AGENTS.ko.md` / `AGENTS.md`                                                 | Agent-facing structure and working boundary. Korean is the source              |
| `GenDocs/Agent/verification.ko.md` / `GenDocs/Agent/verification.md`                     | Verification procedure and result interpretation                               |
| `GenDocs/Agent/verification-checklist.ko.md` / `GenDocs/Agent/verification-checklist.md` | Pre-commit check items only                                                    |
| `GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md` / `.md`                     | Causes and workarounds for verified symptoms                                   |
| `GenDocs/images/mcp-log.png`                                                 | MCP Log tab capture used in the README                                         |
| `rider-mcp-bridge-Docs.slnx`                                                 | Empty documentation solution. Markdown files are registered explicitly         |
| `build.gradle.kts`                                                           | Plugin version, Kotlin and IntelliJ Platform build settings                    |
| `gradle.properties`                                                          | Target Rider version, build-number range, `riderHome`                          |
| `settings.gradle.kts`                                                        | Root project name                                                              |
| `src/main/resources/META-INF/plugin.xml`                                     | Plugin ID, dependencies, extension registration                                |
| `src/main/kotlin/local/mcpbridge/`                                           | All plugin source                                                              |
| `tools/wait_build_notify.py`                                                 | Old build-notification file waiter. See the notes below                        |

Each source file has this role.

| File                                | Role                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
|-------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `McpCallLog.kt`                     | MCP call log bus. Separated per project, keeps only the latest 500 lines per project in memory, and never writes to a file. Argument keys that look like secrets and Bearer tokens are redacted, and long values are truncated. Single calls are logged by `McpProxy`, so built-in tools are included; direct internal-port calls are not                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `BatchToolset.kt`                   | `batch_call` tool. Runs only tools exposed in the session, so a tool turned off in Exposed Tools cannot be bypassed. Internal objects such as the session tool list may have non-public implementation classes (e.g. `StateFlowImpl`), so reflective calls must go through methods declared on a public interface or supertype; calling a public method on the implementation class directly throws `IllegalAccessException`                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `BridgeInstance.kt`                 | Instance identifier. Windows account name plus an 8-character Rider profile path hash                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `BridgeSettings.kt`                 | Application-level settings. Stores only the signal folder `signalDir`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `BuildDiagnosticsStore.kt`          | Latest build diagnostics JSON per project                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `BuildDiagnosticsToolset.kt`        | `get_build_diagnostics`, `proxy_start`, `proxy_stop`, `proxy_status` tools                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `BuildNotifyListener.kt`            | Subscribes to Rider build sessions and collects diagnostic events                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `BuildNotifyStartup.kt`             | Starts the signal watcher when a project opens                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `LinkedSolutionsStartup.kt`         | Opens other solutions listed in the project-root `linked-solutions.txt`, each in its own window. Does nothing when the list is absent                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `BuildNotifyToolWindow.kt`          | **MCP Bridge** tool window. Relay port and Signal folder inputs, with a large separate `MCP Log` tab (single calls and `batch_call` steps, Clear for that project only)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `EditorToolset.kt`                  | `open_at_line`, bookmark, and breakpoint tools                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `McpProxy.kt`                       | Relay proxy. Checks token authentication (`ProxyAuth`, pure logic with unit tests in `src/test`) first and rejects missing or wrong tokens with HTTP `401`, reads the internal MCP endpoint from Rider, forwards requests, and logs single `tools/call` calls (built-in tools included) start/completion/failure to `McpCallLog`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `NotifyWriter.kt`                   | Builds the diagnostics JSON and puts it in `BuildDiagnosticsStore`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `ProxySignalWatcher.kt`             | Watches signal files every second and writes the instance state file                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `RunConfigurationToolset.kt`        | `list_run_configurations`, `select_run_configuration` tools. Reads and switches the selected run configuration through `RunManager` (does not execute it)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `SolutionConfigurationToolset.kt`   | `list_solution_configurations`, `set_solution_configuration` tools. Reads and switches the active configuration/platform through Rider's internal `SolutionConfigurationManager`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |

`client/` is `RiderMcpClient`, the agent client that calls the relay.
It is not plugin source; it is a platform-independent `net10.0` project built separately.
It reads the relay port, open projects, and auth token from the state file and takes the host and
timeout as arguments.
The token is sent only as an `Authorization: Bearer` header and never printed; without a state file it comes from the `RIDER_MCP_TOKEN` environment variable.
Run examples live in the [README client section](README.md#client).

<!-- h:1d384a -->
## Concepts to keep separate

- A Windows account and the agent are different things.
  Rider MCP tools run with the permissions of the Windows account that launched Rider.
- A Rider instance and a project inside it are different things.
  The proxy is one per instance.
  The state file is logically one per instance.
  With the signal folder set to `auto`, copies with the same file name and content are placed in each open project folder; with a folder specified, it is placed only there.
  It is not per-project state, and the full project list is in the `project=` lines.
  Build diagnostics and editor tools are separated per project.
- A signal file and a state file are different things.
  A signal file is a start or stop command.
  A state file holds discovery information and the current port.
- A header and a tool argument are different things.
  Built-in tools select the project with the `rootFolder` argument or the `IJ_MCP_SERVER_PROJECT_PATH` header.
  This plugin's tools select the project with the `targetProjectPath` argument.
  When several projects are open, plugin tools also need both the routing `rootFolder` (or the header) and the selecting `targetProjectPath`.
  Passing only one returns an error asking to specify the project.
- A client configuration attaching the header automatically does not make a project the default.
  Do not describe it that way.
- Built, installed, running, and verified are different states.
  A successful build alone does not mean the new version is installed.
  Do not broaden a result checked in one instance or project to the other.

<!-- h:7a7d30 -->
## How it works

When a project opens, `BuildNotifyStartup` starts the signal watcher.
If the project root contains `linked-solutions.txt`, `LinkedSolutionsStartup` also opens each listed solution in its own window.
Rider cannot nest a solution inside another solution, so it opens the solutions themselves instead of attaching folders.
List paths are relative to that project root and are not hardcoded in code.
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
While the proxy runs it also contains the auth token as a `token=` line.
While the proxy is off, it remains as `port=stopped` and the `token=` line is absent.
On normal Rider exit, the instance deletes its own state file.
Filter leftovers from a force-killed Rider by checking whether `pid=` is alive.

The legacy signal names without an identifier, `rider-mcp-bridge-start.signal` and `rider-mcp-bridge-stop.signal`, are still consumed.
If a signal file contains an `instance=<id>` line, only that instance claims it.
Use the identifier-bearing names for new work.

The relay proxy requires token authentication.
Each start generates a fresh token and writes it to the state file `token=` line; stopping discards the token and removes that line.
Clients send `Authorization: Bearer <token>`; a missing header or a wrong value gets HTTP `401` before the body is read and is not forwarded.
The `Authorization` header is not passed to the internal MCP Server, and the token value never appears in logs or tool responses.
For every incoming request, the relay proxy asks the Rider MCP Server plugin for the current internal endpoint.
If that endpoint cannot be read, the proxy returns `502` instead of guessing a port that might belong to another instance.
Because Rider rejects non-localhost values, the proxy does not forward Host, and it rewrites Origin and Referer to the target endpoint.
It also does not forward the connection-level Expect and Upgrade headers.
Forwarding Expect after the body has already been read makes the internal server drop the request with `502`.
An empty Relay port is assigned automatically.
There is no input field for the internal MCP port.

Build diagnostics are stored per project.
The solution configuration tools read and switch the active configuration/platform pair through Rider's internal `SolutionConfigurationManager`.
The built-in `build_solution_start` has no configuration argument, so the active configuration is switched before building.
The run configuration tools read and switch the selected run configuration through `RunManager`, without executing it.
Errors from these two tool groups are thrown as `McpExpectedError`, so they come back as error responses.
That keeps both direct calls and `batch_call` step-failure detection correct.

`batch_call` runs only tools exposed in the current session.
A tool turned off in Exposed Tools is not in the session list, so a batch call cannot bypass that setting.

The project for `MCP Log` is decided per call.
For a single call, the `targetProjectPath`, `rootFolder`, or `projectPath` argument is checked first, then the `IJ_MCP_SERVER_PROJECT_PATH` header.
`batch_call` step logs stay with the parent call's project.
Calls whose project cannot be determined appear in every project's tool window.
One project's `Clear` does not remove those calls.

<!-- h:fab11e -->
## Working boundary

- The safety boundary is the restricted Windows account.
  In real use, run both Rider and the MCP servers under the restricted account.
  In a Rider launched under the human account, the restricted account's ACL does not block file edits.
- Rider settings and plugins are separate per Windows account.
  Changing accounts means installing the plugin and enabling MCP Server again in that profile.
- Keeping **brave mode** off is recommended.
  Then a confirmation dialog appears before terminal commands and run configurations execute.
- The relay proxy listens on all network interfaces but requires token authentication.
  The token rotates on every start and travels only through the state file, so only whoever can read the state file can call MCP tools with the Rider account's permissions.
  Never put the token value in logs, documents, or chat.
  Still open it only inside a trusted network and limit who can reach it with a firewall.
- Never hardcode the Relay port or the internal MCP endpoint.
  Fetch the real values from the instance state file and from Rider.
- Internal APIs can break when the Rider version changes.
  Check in particular the `McpServerConnectionAddressProvider` reflection, the `LineBookmarkProvider` reflection, `loadBuildEvent` and `prepareSerializers`, and the `events.bin` format in the build event storage.
  Also check `SolutionConfigurationManager` and the `McpCallInfo` and session-handler reflection `batch_call` uses to read the session tool list.
- The original source for tool usage, calling examples, and argument descriptions is the tool descriptions and `inputSchema` returned by MCP `tools/list`.
  When behavior changes, update the `@McpDescription` strings in code.
  The README lists only tool names and purposes, and changes with them only when a name or purpose changes.
  Do not copy tool usage into the documents.
- Bump the plugin version on every build.
  Change `version` in `build.gradle.kts`.
  Match the current version written in README ko/en in the same change.
  The version written in the source `plugin.xml` is overwritten by the Gradle version in the build artifact.
  Do not judge the installed version from the source `plugin.xml` alone.
- Before a recursive delete, list the exact target path first.
  Keep the work under git tracking.

<!-- h:83a0c9 -->
## Build and install

The original build, install, and runtime-check procedure is [Verification](GenDocs/Agent/verification.md).
Do not copy the procedure here.

Build the client with `dotnet build client\RiderMcpClient.csproj -c Release`.
Check it live with `list-tools`, giving the state file and host; the timeout defaults to
300 seconds per request and changes with `--timeout-seconds`.
A client build and a successful `list-tools` are not evidence that the plugin is
installed or that a new version is in effect.

<!-- h:a191ce -->
## Verification checklist

Follow the [verification checklist](GenDocs/Agent/verification-checklist.md) for the detailed items.
Follow [GenDocs/Agent/verification.md](GenDocs/Agent/verification.md) for the build, install, and runtime procedure.
Follow [GenDocs/Agent/troubleshooting/rider-mcp-bridge.md](GenDocs/Agent/troubleshooting/rider-mcp-bridge.md) for troubleshooting.

<!-- h:5cd2a0 -->
## Known stale items and cautions

- `rootFolder` is the argument built-in tools use to select the project.
  Its value must match one of the state file's `project=` lines.
  This plugin's tools use `targetProjectPath` for the same purpose.
- `tools/wait_build_notify.py` waits for `.build-notify.json` to change.
  The current `NotifyWriter` does not write that file.
  It only puts diagnostics into the store.
  The old file-writing code remains uncalled.
  Do not wait for build completion with this script alone.
  Check build diagnostics with the `get_build_diagnostics` tool.
- Omitting the project argument in `get_build_diagnostics` returns the most recent build record.
  Plugin startup does not record diagnostics, so before any build it returns an empty object.
  An unknown or ambiguous project, or one with no recorded build, returns an error response.
- All failures of this plugin's tools are error responses.
  That covers the editor tools, `get_build_diagnostics`, and `batch_call`'s own validation failures.
  `batch_call` step failure detection therefore matches directly.
- `StartMcpProxyAction` and `StopMcpProxyAction` in `McpProxy.kt` are not registered in `plugin.xml`.
  `plugin.xml` has no `<actions>` entry at all, so they cannot be run from a menu.
  The proxy is actually started and stopped from the MCP Bridge tool window buttons, the `proxy_start` and `proxy_stop` tools, and the start and stop signal files.
  The two action classes are currently uncalled code.
- The source `plugin.xml` version can differ from the `build.gradle.kts` version.
  Judge the installed version from the `plugin.xml` inside the build artifact.
- `proxy_stop()` disconnects the agent's own MCP connection.
  Use the start signal file to start it again.
- The name `projectPath` is reserved by the MCP framework for routing.
  When the session already knows the project, the framework strips that name from the served tool schema.
  This plugin's project selector is therefore the schema-visible `targetProjectPath`, and the legacy `projectPath` is accepted only as an alias.
- A `batch_call` through the relay is also logged as a single `[tool]` call.
  That line's project may be inferred from the first step's arguments, while the `[batch]` step lines stay with the parent call's project.
  If the two projects differ, one batch's log can appear split.
- Keep Rider UI terms in English in Korean documents, such as tool window.

<!-- h:067edc -->
## Open decisions

- Cleanup of the old tags `v0.1.9` and `v0.2.10` and old releases is still undecided by the user.
  Both tags point to pre-squash history, and `v0.2.10` exists on the remote.
  Until decided, do not delete tags or releases.
- Whether to delete `StartMcpProxyAction` and `StopMcpProxyAction` is still undecided by the user.
