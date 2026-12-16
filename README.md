# Rider MCP Bridge

[한국어](README.ko.md)

> This project was built 100% by AI.

This is a Rider plugin that registers additional useful MCP tools.
Those tools are not provided by JetBrains Rider's built-in **MCP Server** plugin (`com.intellij.mcpServer`).
The marketplace **MCP Server Extension** (`com.github.tropin.rider-mcp`) does not provide them either.
It also adds a relay proxy so an MCP client on another machine can reach Rider.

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
Reference: [local-connection-log.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/local-connection-log.md)

## Features
| Tool | What it does |
|---|---|
| `get_build_diagnostics(projectPath?)` | Latest build result per project as JSON.<br>Includes status, kind, operation, log file, events (message, code, file, line, column), and output.<br>Omitting `projectPath` returns the most recent diagnostics |
| `open_at_line(filePath, line, column?, projectPath?)` | Opens a file and moves the caret to the 1-based line/column |
| `bookmark_add(listName, filePath, line, description?, projectPath?)` | Adds a line bookmark to a named bookmark list, creating the list if needed.<br>Visible in Rider's Bookmarks tool window |
| `bookmark_remove(listName?, filePath, line, projectPath?)` | Removes a bookmark. Empty `listName` searches all lists |
| `bookmark_update(listName, filePath, line, description?, newLine?, projectPath?)` | Changes a bookmark's description, optionally moves it to `newLine` (0 = keep) |
| `bookmark_list(listName?, projectPath?)` | Lists bookmark lists and their bookmarks (file, line, description). Empty `listName` lists all |
| `bookmark_list_remove(listName, projectPath?)` | Removes a whole bookmark list including its bookmarks |
| `breakpoint_add(filePath, line, projectPath?)` | Adds a line breakpoint, choosing the breakpoint type that can be placed there |
| `breakpoint_remove(filePath, line, projectPath?)` | Removes the line breakpoint at that position |
| `breakpoint_list(projectPath?)` | Lists breakpoints with file, line, enabled state, type |
| `breakpoint_set_enabled(filePath, line, enabled, projectPath?)` | Enables/disables a breakpoint without removing it |
| `list_solution_configurations(projectPath?)` | Lists the solution configurations and target platforms and the active pair as JSON |
| `set_solution_configuration(configuration, platform?, projectPath?)` | Switches the active solution configuration dropdown to the given configuration.<br>Omitting `platform` keeps the current platform, or uses the only platform for that configuration when that pair does not exist.<br>An unknown pair or ambiguous platform changes nothing and returns the available list as an error |
| `list_run_configurations(projectPath?)` | Returns the run configurations and the currently selected one as JSON |
| `select_run_configuration(name, projectPath?)` | Switches the selected run configuration in the toolbar dropdown to the given name without executing it.<br>An unknown or ambiguous name changes nothing and returns the available list as an error |
| `batch_call(calls, stopOnError?, timeoutSeconds?)` | Runs several MCP tool calls in order in one request and returns all results together as JSON.<br>`calls` is a JSON array string like `[{"tool":"name","arguments":{...}}]`; only tools exposed in this session (built-in, extension, and this plugin) can be called.<br>By default the batch stops at the first failed step and later calls are not executed; continuing requires explicitly passing `stopOnError=false`.<br>Each step may carry an `expect` condition (`contains`, `notContains`, or `jsonField` with `equals`); a mismatch counts as that step failing.<br>The result includes `stoppedAt` and `notExecuted`.<br>Passing `timeoutSeconds` limits the whole batch rather than each step; on expiry the running step is cancelled, descendant processes started during that step (such as a terminal command) are killed, and only then is the result returned. In-process work that ignores cancellation is reported with `stillRunning=true` |
| `proxy_start(port?)` / `proxy_stop()` / `proxy_status()` | Starts/stops/reports the relay proxy |


All line numbers are 1-based. `filePath` may be absolute or relative to the project root.
`projectPath` selects the target project when several are open.
Matching uses the base path, ignoring slash direction/case/trailing slash, or the project name.

If omitted while several projects are open, the tool returns the open project list as an error instead of guessing.

The built-in `build_solution_start` has no configuration argument.
To build with a specific configuration, switch the active configuration first with `set_solution_configuration`, then start the build.
For example, after `set_solution_configuration("Debug Editor", "Win64")`, the next build uses that configuration.

Batch calls run one at a time in array order.
For example, switching the configuration and starting a build can be sent together:

```json
[
  {"tool": "set_solution_configuration", "arguments": {"configuration": "Debug Editor", "platform": "Win64"}},
  {"tool": "build_solution_start", "arguments": {}}
]
```

Stopping at the failed step is the default.
The result shows where it stopped in `stoppedAt` and which steps never ran in `notExecuted`.
Pass `stopOnError=false` explicitly to continue after failures.
A step whose tool returns an error, such as giving `set_solution_configuration` an unknown configuration, is also marked as failed.
Expected results per step go in `expect`.
For example, `{"tool": "proxy_status", "arguments": {}, "expect": {"contains": "running"}}`
fails that step when the result does not contain `running`.
`batch_call` itself cannot be nested.

The whole-batch time limit goes in `timeoutSeconds`.
It is not measured per step; it is judged by the time elapsed since the batch started.
For example, `batch_call(calls, timeoutSeconds=120)` keeps the whole batch within 120 seconds.
The value must be greater than 0 and at most 86400, and may be fractional.
Omitting it runs without a time limit, as before.

When the limit expires, cancellation is requested for the running step.
Work running as a subprocess, such as a terminal command, is actually killed:
descendant processes of Rider that started during that step are terminated before the result is returned.
Because the kill is confirmed first, the result can come back a few seconds after the limit.
Killed processes are listed in that step's `killedProcesses` with pid and executable path.
Later steps are not executed even with `stopOnError=false`, and appear in `notExecuted`.
The overall result shows `timedOut=true`, the step it stopped at in `stoppedAt`, and the actual elapsed time in `elapsedSeconds`.

In-process work that ignores cancellation cannot be forced to stop.
In that case the step reports `cancelled=false` and `stillRunning=true`, the result is returned, and the work may keep running in the background.
If descendant processes could not be checked, that is reported as `stillRunningPossible=true` as well.
A process that detached itself from Rider's process tree cannot be found, so it can escape the kill.
Conversely, a helper process Rider happened to start during the step can become a kill candidate, so the killed list is reported as-is in the result.

## Usage

1. Build the plugin: `gradle buildPlugin`.
   This repository has no Gradle wrapper, so the `gradle` command must be on PATH.
   It requires a local Rider installation; set `riderHome` in `gradle.properties`.
2. Start Rider under a restricted Windows account so Rider MCP tools stay inside that account's ACL boundary.
3. Install `build/distributions/rider-mcp-bridge-<version>.zip` in Rider via *Settings | Plugins | Install Plugin from Disk*.
   Then restart Rider.
4. Enable Rider's MCP Server under *Settings | AI | MCP Server*.
   Keeping **brave mode** off is recommended.
   Then a confirmation dialog appears before terminal commands and run configurations execute.
5. Open a project. The plugin only becomes active once a project is open.

6. To start the relay manually, open the **MCP Bridge** tool window at the bottom of Rider.
   If it is hidden, open it from *View | Tool Windows | MCP Bridge*.

**Signal folder** is the folder the plugin watches for signal files every second. Input applies immediately.
Empty or `auto` uses the open project folders; a path uses that folder. Set it to a folder with write permission.

The **Relay port** field is assigned automatically if empty. There is no field for Rider's internal MCP port.
Pressing Start writes the assigned port to `port=` in the state file.
Pressing Stop closes the port and the state file remains with `port=stopped`.
The state file is deleted when Rider exits.

#### Signal file
Rider's MCP Server is reachable only from localhost.
The relay proxy forwards external MCP requests to Rider's local endpoint.
Because Rider rejects non-localhost values, the request's Origin/Referer are rewritten to the target endpoint.

Rider's built-in MCP endpoint address can be checked in a copied configuration.
Copy that configuration with the **Copy HTTP Stream Config** button under *Settings | AI | MCP Server* in Rider.

For every request that arrives on its own port, the relay proxy asks Rider's MCP Server plugin for the current endpoint.
Then it forwards the request.

The agent can create signal files through Windows MCP and check the port in the state file to connect.

`<instance> = <windows-account>-<profile hash>` (the profile hash is 8 characters)

- `rider-mcp-bridge-<instance>-start.signal` When this signal file appears, that instance starts its proxy on an automatic free port.
  It writes the port into its state file and deletes the signal file.

- `rider-mcp-bridge-<instance>-stop.signal` When this signal file appears, that instance deletes the signal file and stops the proxy.
  The state file remains with `port=stopped`.

- `rider-mcp-bridge-<instance>.txt` The state file. Deleted when Rider exits.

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

#### Agent
One endpoint serves every open project; projects are not distinguished by port.
Built-in tools select the project per request with the `IJ_MCP_SERVER_PROJECT_PATH` header.
This plugin's editing tools use the `projectPath` argument.

Agent procedure

1. List `rider-mcp-bridge-*.txt` in the project root folder (or the configured signal folder) and pick the instance you want.
   Consider the `account=`, `pid=`, and `project=` information in the file.

2. Create that instance's start signal file (its name is in the state file's `startSignal=` line).
   Create it through Windows MCP. The account Windows MCP runs under needs write access to that folder.

3. Wait about 2 seconds (the watcher polls every 1 second).
   Then read the same state file again and check that `port=` is now a number.
   Also check that its `instance=`/`account=`/`pid=` lines match the instance you addressed.
   If it still says `stopped`, wait and retry.
4. Connect the MCP client to `http://<host>:<port>/stream` (note: `/stream`, not `/mcp`).
   The header is in the form `IJ_MCP_SERVER_PROJECT_PATH: <project base path>`, and the value comes from a `project=` line.

5. To stop, create that instance's stop signal file, wait about 2 seconds, and confirm the state file now says `port=stopped`.

### Rider instances

Each instance only consumes signals with its own instance name.
It writes only its own single state file, so instances do not steal signals or overwrite each other's files.
Each instance's relay forwards to its own Rider's MCP endpoint, read from that Rider at request time.
If that endpoint cannot be read, the relay returns `502` instead of guessing a port that might belong to the other instance.

The **MCP Bridge** plugin's tool window shows that instance's identifier and file names.

### Calling tools

- Built-in Rider tools use the `IJ_MCP_SERVER_PROJECT_PATH` header to select the project.
  The old argument name `rootFolder` was not found in the current built-in tools,
  so use it only when it actually appears in the tool list.
  This plugin's editor/bookmark/breakpoint tools use `projectPath` for the same purpose.
  Without it, this plugin's tools return the open project list as an error.

- `get_build_diagnostics(projectPath?)` returns diagnostics per project; omitting it returns the most recent diagnostics.
  `proxy_start` / `proxy_stop` / `proxy_status` have no project argument. The proxy is one per Rider instance.
- After starting a build (`build_solution_start`), call `get_build_diagnostics(projectPath)` for the actual compiler errors.

- `proxy_start(port)` / `proxy_stop()` / `proxy_status()` work only while already connected (i.e. the proxy is running).
  They are for restart/status, not for initial connection. `proxy_stop()` disconnects the agent's own MCP connection.
  Restart via the start signal file.

## Documentation

- Agent-facing structure and verification checklist: [AGENTS.md](AGENTS.md)
- Build, install, and runtime verification procedure and troubleshooting: [GenDocs/verification.md](GenDocs/verification.md)
- Verification checklist: [GenDocs/verification-checklist.md](GenDocs/verification-checklist.md)
