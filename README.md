# Rider MCP Bridge

[한국어](README.ko.md)

> This project was built 100% by AI.

> Audience: this document is for users.

This is a Rider plugin that registers additional useful MCP tools.
Those tools are not provided by JetBrains Rider's built-in **MCP Server** plugin (`com.intellij.mcpServer`).
The marketplace **MCP Server Extension** (`com.github.tropin.rider-mcp`) does not provide them either.
It also adds a relay proxy so an MCP client on another machine can reach Rider.
The current plugin version is 0.3.9.
The source of the version is `version` in `build.gradle.kts`.

## Overview

The diagram below shows the connection and call flow at a glance.
Details are in the tool layers, connection, features, and usage sections below.

```mermaid
flowchart LR
    Agent["MCP client<br/>(agent)"]
    subgraph Instance["One Rider instance"]
        Relay["rider-mcp-bridge<br/>relay proxy"]
        Builtin["Rider built-in MCP Server<br/>basic tools"]
        Plugin["This plugin's tools<br/>build diagnostics, editing, configurations"]
        Batch["batch_call<br/>runs exposed tools in order"]
        Log["MCP Log<br/>per-project tool window"]
    end
    Project["Open project"]
    Agent -->|"per-instance relay port"| Relay
    Relay --> Builtin
    Relay --> Plugin
    Relay --> Batch
    Batch -->|"calls each step"| Builtin
    Batch -->|"calls each step"| Plugin
    Builtin --> Project
    Plugin --> Project
    Relay -.->|"logs single calls"| Log
    Batch -.->|"logs batch steps"| Log
```

In short:

- There is one relay proxy per Rider instance, and its actual port comes from that instance's state file.
- Projects are not separated by port, so built-in tools pick the target with `rootFolder` or a header and this plugin's tools pick it with `projectPath`.
- `batch_call` runs only the tools exposed in the session, in order, and stops at the first failure by default.
- `MCP Log` is separated per project and shows single calls and `batch_call` steps in that project's tool window.
- Tool execution permissions follow the Windows account Rider runs under.

## Tool layers

This assumes three plugins are used.

1. Built-in MCP Server (`com.intellij.mcpServer`) — the server itself and the basic tools
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider-specific `rider_*` tools
3. rider-mcp-bridge (this plugin) — relay proxy and additional tools

Specific features the built-in tools do not support have to be implemented as a plugin that uses internal APIs.
Number 2 is probably a plugin someone made for that reason.
Number 3 implements features for personal needs that 1 and 2 did not satisfy.

## Connection

Rider MCP tools run with the permissions of the account Rider itself runs under.
For this PC's connection setup, see the [local connection log](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/local-connection-log.md).

## Features

| Tool                                                                              | What it does                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
|-----------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `get_build_diagnostics(projectPath?)`                                             | Latest build result per project as JSON.<br>Includes status, kind, operation, log file, events (message, code, file, line, column), and output.<br>Omitting `projectPath` returns the most recent diagnostics                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `open_at_line(filePath, line, column?, projectPath?)`                             | Opens a file and moves the caret to the 1-based line/column.<br>Omitting `column` means column 1                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| `bookmark_add(listName, filePath, line, description?, projectPath?)`              | Adds a line bookmark to a named bookmark list, creating the list if needed.<br>Visible in Rider's Bookmarks tool window                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `bookmark_remove(listName?, filePath, line, projectPath?)`                        | Removes a bookmark. Empty `listName` searches all lists                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `bookmark_update(listName, filePath, line, description?, newLine?, projectPath?)` | Changes a bookmark's description, optionally moves it to `newLine` (omitted or 0 = keep).<br>Omitting `description` clears the description                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `bookmark_list(listName?, projectPath?)`                                          | Lists bookmark lists and their bookmarks (file, line, description). Empty `listName` lists all                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `bookmark_list_remove(listName, projectPath?)`                                    | Removes a whole bookmark list including its bookmarks                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| `breakpoint_add(filePath, line, projectPath?)`                                    | Adds a line breakpoint, choosing the breakpoint type that can be placed there                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| `breakpoint_remove(filePath, line, projectPath?)`                                 | Removes the line breakpoint at that position                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| `breakpoint_list(projectPath?)`                                                   | Lists breakpoints with file, line, enabled state, type                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| `breakpoint_set_enabled(filePath, line, enabled, projectPath?)`                   | Enables/disables a breakpoint without removing it                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `list_solution_configurations(projectPath?)`                                      | Lists the solution configurations and target platforms and the active pair as JSON.<br>Returns `project`, `active` (`configuration`, `platform`), and the `available` list                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `set_solution_configuration(configuration, platform?, projectPath?)`              | Switches the active solution configuration dropdown to the given configuration and returns the active pair after the switch as JSON.<br>Configuration and platform names match case-insensitively.<br>Omitting `platform` uses the only platform for that configuration when there is one, and otherwise keeps the current platform.<br>An unknown pair or ambiguous platform changes nothing and returns the available list as an error                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| `list_run_configurations(projectPath?)`                                           | Returns the run configurations and the currently selected one as JSON.<br>Returns `project`, `selected`, and the `available` list, whose entries hold `name`, `type`, and `selected`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| `select_run_configuration(name, projectPath?)`                                    | Switches the selected run configuration in the toolbar dropdown to the given name without executing it, and returns the selection after the switch as JSON.<br>The name matches case-insensitively.<br>An unknown or ambiguous name changes nothing and returns the available list as an error                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `batch_call(calls, stopOnError?, timeoutSeconds?, maxTextCharsPerCall?, maxTotalTextChars?)`| Runs several MCP tool calls in order in one request and returns all results together as JSON.<br>`calls` is a JSON array string like `[{"tool":"name","arguments":{...}}]`; only tools exposed in this session (built-in, extension, and this plugin) can be called.<br>The tool name may be the short name or the fully qualified name, and an ambiguous short name returns an error.<br>A tool turned off in Exposed Tools is not in the session list, so it cannot run through a batch call either.<br>By default the batch stops at the first failed step and later calls are not executed; continuing requires explicitly passing `stopOnError=false`.<br>Each step may carry an `expect` condition (`contains`, `notContains`, or `jsonField` with an optional `equals`); a mismatch counts as that step failing.<br>The result includes `stoppedAt` and `notExecuted`.<br>Passing `timeoutSeconds` limits the whole batch rather than each step; on expiry the running step is canceled, descendant processes started during that step (such as a terminal command) are killed, and only then is the result returned.<br>In-process work that ignores cancellation is reported with `stillRunning=true`, and descendant processes that could not be killed appear in `survivingProcesses` |
| `proxy_start(port?)` / `proxy_stop()` / `proxy_status()`                          | Starts/stops/reports the relay proxy.<br>`proxy_start` returns `port=<number>`, and omitting `port` assigns a free port automatically.<br>`proxy_status` returns whether it is running, its port, and `instance`, `account`, `pid`, and `target`.<br>`proxy_stop` also disconnects the agent's own MCP connection                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |

All line numbers are 1-based.
`filePath` may be absolute or relative to the project root.
`projectPath` selects the target project when several are open.
The built-in MCP routing `rootFolder` (or the `IJ_MCP_SERVER_PROJECT_PATH` header) must be given as well; passing only one returns an error asking to specify the project.
Matching uses the base path, ignoring slash direction/case/trailing slash, or the project name.

The editor tools and the solution and run configuration tools use the single open project when `projectPath` is omitted and only one project is open.
With several projects open, they return the open project list as an error instead of guessing.
`get_build_diagnostics` is the exception.
Omitting it returns the most recent diagnostics across projects.
If the named project has no diagnostics, it returns JSON with an `error` entry.

The built-in `build_solution_start` has no configuration argument.
To build with a specific configuration, switch the active configuration first.
Use `set_solution_configuration`, then start the build.
For example, after `set_solution_configuration("Debug Editor", "Win64")`, the next build uses that configuration.

Batch calls run one at a time in array order.
For example, switching the configuration and starting a build can be sent together:

```json
[
  {"tool": "set_solution_configuration", "arguments": {"configuration": "Debug Editor", "platform": "Win64"}},
  {"tool": "build_solution_start", "arguments": {}}
]
```

If a step's `arguments` contain `projectPath`, that project is used for that step.
Otherwise the step inherits the project set by the `IJ_MCP_SERVER_PROJECT_PATH` header on the `batch_call` request.
A tool turned off in Exposed Tools is not in the session's exposed tool list.
So it cannot run through a batch call either.
If a short tool name matches several tools, that is an ambiguity error, and the fully qualified name must be used.

Stopping at the failed step is the default.
The result shows where it stopped in `stoppedAt` and which steps never ran in `notExecuted`.
Pass `stopOnError=false` explicitly to continue after failures.
A step whose tool returns an error is also marked as failed.
Giving `set_solution_configuration` an unknown configuration is one such case.
Expected results per step go in `expect`.
For example, `{"tool": "proxy_status", "arguments": {}, "expect": {"contains": "running"}}` fails that step when the result does not contain `running`.
`jsonField` finds a value in the result JSON by a dotted path such as `a.b.0.c`.
With `equals`, the value must equal it.
Without `equals`, only the presence of the path is checked.
For example, attach this `expect` to a step.

```json
{"jsonField": "active.configuration", "equals": "Debug Editor"}
```
Errors from the solution and run configuration tools, such as an unknown name, come back as error responses, so that step fails.
Some editor tools and `get_build_diagnostics` return errors as a string or as `error` JSON.
For such steps, check the failure directly with an `expect` such as `notContains`.
`batch_call` itself cannot be nested.

Progress is shown large in the `MCP Log` tab of the **MCP Bridge** plugin's tool window, separate from the proxy connection tab.
The format and colors match the Windows-MCP server console log.
A batch is wrapped in magenta border lines with a `[batch #id]` label, step lines are indented, the timestamp is dim, start `>>` is cyan, completion `OK` is green, failure `FAIL` is red, and skipped `WARN` is yellow, with markers in bold.
Arguments are delimited as `key="value"` joined by ` | `, and long values are truncated for display.
Single calls are logged in the same tab with a cyan `[tool]` label.
A `batch_call` through the relay is also logged as a `[tool]` line, and its steps are logged as `[batch #id]` lines.
The relay proxy records each `tools/call` request, so Rider built-in tools and this plugin's tools are both included.
Calls made directly to the internal MCP port bypass the proxy and are not logged.
Logs are separated per project.
Each project's tool window shows only that project's calls.
Only the latest 500 lines per project are kept in memory, and nothing is written to a file.
The `Clear` button empties only that project's log and leaves other projects' logs intact.
A single call's project is decided by its `rootFolder` or `projectPath` argument first, then by the request header.
`batch_call` step logs stay with the parent call's project.
Calls whose project cannot be determined are shown in every project's tool window.
One project's `Clear` does not remove those calls.

Below is the MCP Log tab after a real `batch_call`.
Single calls appear as `[tool]` lines, and batch steps appear as `[batch #id]` lines inside the magenta border.

![MCP Log tab of the MCP Bridge tool window](GenDocs/images/mcp-log.png)

The whole-batch time limit goes in `timeoutSeconds`.
It is not measured per step; it is judged by the time elapsed since the batch started.
For example, `batch_call(calls, timeoutSeconds=120)` keeps the whole batch within 120 seconds.
The value must be finite, greater than 0, and at most 86400, and may be fractional.
Omitting it runs without a time limit, as before.

Text results have no size cap by default.
Passing `maxTextCharsPerCall` or `maxTotalTextChars` caps text per step or across the batch, and capped steps are marked `truncated=true`.
A capped `structuredContent` is returned as `structuredText` instead.

When the limit expires, cancellation is requested for the running step.
Work running as a subprocess, such as a terminal command, is actually killed:
descendant processes of Rider that started during that step are terminated before the result is returned.
Because the kill is confirmed first, the result can come back a few seconds after the limit.
Killed processes are listed in that step's `killedProcesses` with pid and executable path.
Descendant processes that survived the kill appear in `survivingProcesses` in the same form.
Later steps are not executed even with `stopOnError=false`, and appear in `notExecuted`.
The overall result shows `timedOut=true`, the step it stopped at in `stoppedAt`, and the actual elapsed time in `elapsedSeconds`.

In-process work that ignores cancellation cannot be forced to stop.
In that case the step reports `cancelled=false` and `stillRunning=true`.
The result is returned, and the work may keep running in the background.
If descendant processes could not be checked, that is reported as `stillRunningPossible=true` as well.
A process that detached itself from Rider's process tree cannot be found, so it can escape the kill.
Conversely, a helper process Rider happened to start during the step can become a kill candidate.
That is why the killed list is reported as-is in the result.

## Usage

1. Build the plugin: `gradle buildPlugin`.
   This repository has no Gradle wrapper, so the `gradle` command must be on PATH.
   When `riderHome` in `gradle.properties` is empty, the build downloads the Rider named by `platformVersion`.
   Set `riderHome` to a local Rider installation folder only when internal API classes cannot be found.
2. Start Rider under a restricted Windows account so Rider MCP tools stay inside that account's ACL boundary.
3. Install `build/distributions/rider-mcp-bridge-<version>.zip` in Rider via *Settings | Plugins | Install Plugin from Disk*.
   Then restart Rider.
4. Enable Rider's MCP Server under *Settings | AI | MCP Server*.
   Keeping **brave mode** off is recommended.
   Then a confirmation dialog appears before terminal commands and run configurations execute.
5. Open a project.
   The plugin only becomes active once a project is open.
6. To start the relay manually, open the **MCP Bridge** tool window at the bottom of Rider.
   If it is hidden, open it from *View | Tool Windows | MCP Bridge*.

**Signal folder** is the folder the plugin watches for signal files every second.
Input applies immediately.
Empty or `auto` uses the open project folders; a path uses that folder.
Set it to a folder with write permission.

The **Relay port** field is assigned automatically if empty.
There is no field for Rider's internal MCP port.
Pressing Start writes the assigned port to `port=` in the state file.
Pressing Stop closes the port and the state file remains with `port=stopped`.
The state file is deleted when Rider exits.

### Signal file

Rider's MCP Server is reachable only from localhost.
The relay proxy forwards external MCP requests to Rider's local endpoint.
Because Rider rejects non-localhost values, the request's Host is not forwarded.
Origin and Referer are rewritten to the target endpoint.

Rider's built-in MCP endpoint address can be checked in a copied configuration.
Copy that configuration with the **Copy HTTP Stream Config** button under *Settings | AI | MCP Server* in Rider.

For every request that arrives on its own port, the relay proxy asks Rider's MCP Server plugin for the current endpoint.
Then it forwards the request.

The agent can create signal files through Windows-MCP and check the port in the state file to connect.

`<instance> = <windows-account>-<profile hash>` (the profile hash is 8 characters)

- `rider-mcp-bridge-<instance>-start.signal`
  When this signal file appears, that instance starts its proxy on an automatic free port.
  It writes the port into its state file and deletes the signal file.

- `rider-mcp-bridge-<instance>-stop.signal`
  When this signal file appears, that instance deletes the signal file and stops the proxy.
  The state file remains with `port=stopped`.

- `rider-mcp-bridge-<instance>.txt`
  The state file.
  It is deleted when Rider exits.

   ```
   port=<number, or stopped>
   instance=<instance identifier>
   account=<windows account Rider runs under>
   pid=<Rider process ID>
   target=<relay target endpoint, or unknown>
   config=<Rider profile folder>
   startSignal=<start signal file name>
   stopSignal=<stop signal file name>
   project=<base path of an open project>
   project=<another open project>
   ```

This is how the agent finds out which instances exist and which port the proxy is running on.
If `pid=` is not alive, the file is an invalid leftover from a force-killed Rider.

### Agent

One endpoint serves every open project; projects are not distinguished by port.
Built-in tools select the project per request with the `IJ_MCP_SERVER_PROJECT_PATH` header.
This plugin's editing tools use the `projectPath` argument.

Agent procedure

1. List `rider-mcp-bridge-*.txt` in the project root folder (or the configured signal folder).
   Pick the instance you want from that list.
   With the signal folder set to `auto`, the state file appears in each open project folder.
   Consider the `account=`, `pid=`, and `project=` information in the file.

2. Create that instance's start signal file (its name is in the state file's `startSignal=` line).
   Create it through Windows-MCP.
   The account Windows-MCP runs under needs write access to that folder.

3. Wait about 2 seconds (the watcher polls every 1 second).
   Then read the same state file again and check that `port=` is now a number.
   Also check that its `instance=`/`account=`/`pid=` lines match the instance you addressed.
   If it still says `stopped`, wait and retry.
4. Connect the MCP client to `http://<host>:<port>/stream` (note: `/stream`, not `/mcp`).
   The header is in the form `IJ_MCP_SERVER_PROJECT_PATH: <project base path>`, and the value comes from a `project=` line.

5. To stop, create that instance's stop signal file, wait about 2 seconds, and confirm the state file now says `port=stopped`.

### Rider instances

Each instance consumes signals with its own instance name.
The legacy signal names without an identifier are also consumed, for compatibility.
A legacy signal with an `instance=<id>` line in its content is claimed only by that instance.
Without that line, the first instance to claim it consumes it.
Use the identifier-bearing signal names for new work.
Each instance writes only its own single state file, so instances do not overwrite each other's state files.
Each instance's relay forwards to its own Rider's MCP endpoint, read from that Rider at request time.
If that endpoint cannot be read, the relay returns `502`.
It does not guess a port that might belong to another instance.

The **MCP Bridge** plugin's tool window shows that instance's identifier, account, and pid.
It also shows the signal and state file names, the watched folders, and the relay target.

### Calling tools

- Built-in Rider tools use the `rootFolder` argument or the `IJ_MCP_SERVER_PROJECT_PATH` header to select the project.
  The `rootFolder` value must match an open project path.
  This plugin's editor tools and solution and run configuration tools use `projectPath` for the same purpose.
  Omitting it uses the single open project when only one is open.
  With several open, the open project list comes back as an error.

- `get_build_diagnostics(projectPath?)` returns diagnostics per project; omitting it returns the most recent diagnostics.
  `proxy_start` / `proxy_stop` / `proxy_status` have no project argument.
  The proxy is one per Rider instance.
  The `batch_call` call's own project is set by its `rootFolder` argument or the request header.
  A step uses its `arguments` `projectPath` when present and otherwise inherits the parent call's project.
- After starting a build (`build_solution_start`), call `get_build_diagnostics(projectPath)` for the actual compiler errors.

- `proxy_start(port)` / `proxy_stop()` / `proxy_status()` work only while already connected (i.e. the proxy is running).
  They are for restart/status, not for initial connection.
  `proxy_stop()` disconnects the agent's own MCP connection.
  Restart via the start signal file.

## Documentation

- Agent-facing structure and working boundary: [AGENTS.md](AGENTS.md)
- Agent-facing build, install, and runtime verification procedure: [GenDocs/verification.md](GenDocs/verification.md)
- Agent-facing verification checklist: [GenDocs/verification-checklist.md](GenDocs/verification-checklist.md)
- Agent-facing troubleshooting: [GenDocs/troubleshooting/rider-mcp-bridge.md](GenDocs/troubleshooting/rider-mcp-bridge.md)
