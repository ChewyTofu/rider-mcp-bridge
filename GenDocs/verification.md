# Verification procedure and troubleshooting

[한국어](verification.ko.md)

> This project was built 100% by AI.

This document is the procedure for building, installing, and runtime-checking rider-mcp-bridge.
Structure and working boundary are in [AGENTS.md](../AGENTS.md).
User-facing explanation is in [README.md](../README.md).

## Name the target first

Before verification, write down the following by name.

- The target Windows account
- The target Rider instance identifier
- The target project's base path
- The plugin version to install

Do not mix up a Rider instance and a project.
The proxy and the signal and state files are one per instance.
Build diagnostics and editor tools are separated per project.
Report built, installed, running, and verified separately.

## Build

This repository has no Gradle wrapper.
First check whether the `gradle` command is on PATH.
On this PC, run `C:\Tools\gradle\bin\gradle.bat` directly.
The JDK is at `C:\Tools\jdk`.
On another PC, check the actual locations.

Before building, check the following.

1. The `version` in `build.gradle.kts` was bumped.
2. `platformVersion` in `gradle.properties` matches the installed Rider version.
3. `pluginSinceBuild` and `pluginUntilBuild` match that Rider's build-number range.
4. `riderHome` is empty, or when filled in, points at an actual Rider installation folder.

Build it.

```text
gradle buildPlugin
```

The artifact is `build/distributions/rider-mcp-bridge-<version>.zip`.
Open `META-INF/plugin.xml` inside the jar in the zip and check that `<version>` shows the new version.
The source `plugin.xml` version is overwritten by the Gradle version in the artifact.
Do not judge from the source version alone.

## Install

Rider settings and plugins are separate per Windows account.
Install in the target account's Rider.

1. Start Rider under the target account.
2. Install the new zip via *Settings | Plugins | Install Plugin from Disk*.
3. Restart Rider.
4. Enable MCP Server under *Settings | AI | MCP Server*.
5. Check that **brave mode** is off.
6. Open a project.
7. Open the **MCP Bridge** tool window at the bottom.
   If it is hidden, open it from *View | Tool Windows | MCP Bridge*.
8. Record the instance identifier, account, and pid from the tool window.

## Connect via signal files

If the signal folder is empty or `auto`, the state file appears in the open project folders.
If a path is set, it appears in that folder.

1. List `rider-mcp-bridge-*.txt` in the signal folder.
2. Pick the file whose `account=`, `pid=`, and `project=` match the target instance.
3. Check that `pid=` is alive.
   A file with a dead pid is a stale leftover from a force-killed Rider.
4. Create the start signal file with the name on the `startSignal=` line.
5. Wait about 2 seconds.
   The watcher polls every second.
6. Read the same state file again and check that `port=` became a number.
   Also check that `instance=`, `account=`, and `pid=` are unchanged.
7. Connect the MCP client to `http://<host>:<port>/stream`.
   It is `/stream`, not `/mcp`.
8. The header has the form `IJ_MCP_SERVER_PROJECT_PATH: <project base path>`.
   Take the value from a `project=` line in the state file.
9. Check that the tool list shows all 19 of this plugin's tools.
   They are `get_build_diagnostics`, `open_at_line`, `bookmark_add`, `bookmark_remove`, `bookmark_update`, `bookmark_list`, `bookmark_list_remove`, `breakpoint_add`, `breakpoint_remove`, `breakpoint_list`, `breakpoint_set_enabled`, `list_solution_configurations`, `set_solution_configuration`, `list_run_configurations`, `select_run_configuration`, `batch_call`, `proxy_start`, `proxy_stop`, and `proxy_status`.
10. Check that the instance, account, and pid in the `proxy_status()` result match the target.

To stop, create the stop signal file with the `stopSignal=` name.
After about 2 seconds, check that the state file says `port=stopped`.
Stopping with the `proxy_stop()` tool disconnects the agent's own MCP connection.
Use the start signal file to start it again.

## Feature checks

With two projects open, check the following separately.

1. Build each project.
2. Call `get_build_diagnostics(projectPath)` for each project.
3. Check that each result holds its own project's status and events.
4. Check that omitting `projectPath` returns the most recent diagnostics.
5. Check that naming a project with no diagnostics returns `error` JSON.

For editor tools, check the following.

1. Open a file with `open_at_line` and check the caret position.
   Omitting `column` means column 1.
2. Create a test bookmark list and add, list, update, and remove a bookmark.
3. When the test ends, remove the whole bookmark list.
4. Add, list, disable, and remove a test breakpoint.
5. With several projects open and `projectPath` omitted, check that the project-list error comes back.

With two or more Rider instances running, check the following.

1. A separate state file appears per instance.
2. One side's start signal does not turn on the other side's proxy.
3. Each proxy returns its own Rider's tool list.
4. Stopping one side leaves the other side's state file `port=` unchanged.
5. Only one instance claims a legacy signal file without an identifier.
6. A legacy signal file whose content holds an `instance=<id>` line is claimed only by that instance.

For configuration switching and batch calls, check the following.

1. Check the active pair and the available pairs with `list_solution_configurations`.
2. Switch to another configuration, list again, and restore the original configuration.
3. Check that configuration and platform names match even with different casing.
4. Check that omitting `platform` uses the only platform or keeps the current platform.
5. Give an unknown configuration and check that an error comes back and the active pair does not change.
6. Check the selected configuration and the available list with `list_run_configurations`.
7. Select another run configuration, list again, and restore the original selection.
8. Check that selecting does not execute the run configuration.
9. Give an unknown or ambiguous name and check that an error comes back and the selection does not change.
10. Check that `batch_call` returns two or more tools in order in one response.
    Also check that text results have no size cap by default, and that passing `maxTextCharsPerCall` or `maxTotalTextChars` truncates them with `truncated=true`.
11. Check that `stoppedAt` and `notExecuted` are right at a failed step, and that later steps run with `stopOnError=false`.
12. Check that `expect` mismatches in `contains`, `notContains`, and `jsonField` stop the batch as a step failure.
13. Check that a step's `arguments` `projectPath` selects that step's project.
14. Check that exceeding `timeoutSeconds` gives `timedOut=true`, later steps do not run, and the cancellation and `stillRunning` reporting matches the actual state.
15. Check that processes killed on timeout appear in `killedProcesses` and surviving processes appear in `survivingProcesses`.
16. Check that a non-finite `timeoutSeconds`, or one at or below 0 or above 86400, is rejected.
17. Check that nested `batch_call`, an unknown tool, and a tool turned off in Exposed Tools do not run through a batch call.
18. Check that a tool with an ambiguous short name runs only by its fully qualified name.
19. Check that the separate `MCP Log` tab in the **MCP Bridge** tool window, shown large, shows batch borders, start, each step, completion, and failures in the same format and colors as the Windows-MCP console, and that step arguments are delimited as `key="value"` joined by ` | `.
    Also check failed and not-executed steps (`WARN`).
    With two projects open, check that one project's calls do not appear in the other project's `MCP Log`, and that one project's `Clear` does not empty the other project's log.
20. Check that single calls through the relay, built-in tools included, are logged with the `[tool]` label for start/completion/failure.
    Check that direct internal-port calls are not logged.
21. Check that a call whose project cannot be determined appears in every project's `MCP Log` and is not removed by one project's `Clear`.
    Also check the `[tool]` line for a `batch_call` through the relay and its `[batch]` step lines.

## Documentation checks

Pre-commit items live only in the [verification checklist](verification-checklist.md).
This section records only the Rider Problems inspection procedure.

1. Open the `rider-mcp-bridge-Docs.slnx` project in Rider under the restricted account `Muse`.
2. Open each of the 8 managed documents one at a time.
   They are `AGENTS.ko.md`, `AGENTS.md`, `README.ko.md`, `README.md`, `GenDocs/verification.ko.md`, `GenDocs/verification.md`, `GenDocs/verification-checklist.ko.md`, and `GenDocs/verification-checklist.md`.
3. Each time a file opens, check that the File tab of the Problems window points at that file.
   Wait for analysis to finish, then read the warning list.
4. Fix table-format warnings by aligning the pipes manually to the cell widths.
5. Do not treat an empty result from `lint_files`, `get_file_problems`, or `get_project_problems` as proof that checking is done.
6. Report the warning count and content per file.
   Warnings not fixed and files not checked go in the remaining items, not hidden.

For confirmed Rider problems, their causes, and workarounds, follow [Rider Troubleshooting](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/troubleshooting/rider-troubleshooting.md) in muse-local-setup-log.

## Troubleshooting

| Symptom                                                                    | Check first                                                                                                                                            |
|----------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| The `gradle` command is not found                                          | This repository has no wrapper. Check the Gradle executable path and PATH                                                                              |
| Internal API classes are not found                                         | Check `riderHome` in `gradle.properties`, the Rider version, and the build-number range                                                                |
| Installed, but no tool window                                              | Check that the account that installed it matches the running Rider's account, and that a project is open                                               |
| No state file appears                                                      | Check that a project is open and that the signal folder is writable                                                                                    |
| `port=stopped` stays after creating the start signal                       | Check the instance identifier in the signal file name, the signal folder, and whether Rider is running                                                 |
| Connecting returns `502`                                                   | Check that MCP Server is on under *Settings \| AI \| MCP Server*. If the internal endpoint cannot be read, the proxy returns `502` instead of guessing |
| A tool touches the wrong project                                           | Check that the header value and the `projectPath` argument are the target project's base path                                                          |
| Build diagnostics are empty                                                | Check that the project was built in this Rider and that `projectPath` is correct                                                                       |
| An old state file remains                                                  | Check whether `pid=` is alive. A dead pid means a force-killed Rider leftover                                                                          |
| The connection drops after `proxy_stop()`                                  | That is expected. Start it again with the start signal file                                                                                            |
| No solution configurations are found                                       | Check whether the solution is still loading and whether the target project is a solution project                                                       |
| A run configuration name is ambiguous                                      | Compare the `type` values in `list_run_configurations`. With several entries of the same name, nothing is selected                                     |
| A tool is not found in `batch_call`                                        | Check whether that tool is exposed in this session. A tool turned off in Exposed Tools does not run through a batch call either                        |
| A `batch_call` step is marked successful but its result is an error string | Some editor tools and diagnostics return errors as a normal result. Check directly with an `expect` such as `notContains`                              |
| Work keeps running after a timeout                                         | Check the step's `stillRunning`, `stillRunningPossible`, and `survivingProcesses`. In-process work cannot be forced to stop                            |

## Report format

Write verification results split as follows.

- The built version and the artifact zip path
- The Windows account and Rider instance it was installed in
- The projects checked
- The items actually run and checked
- The failed and skipped items
- The items not checked
- Per-file Problems results, if documentation was checked

Do not broaden a result checked in one instance or project to the other.
