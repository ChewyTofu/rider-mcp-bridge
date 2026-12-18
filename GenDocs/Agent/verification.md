<!-- h:020fc1 -->
# Verification procedure

[한국어](verification.ko.md)

> This project was built 100% by AI.

> Audience: this document is for agents.

This document is the procedure for building, installing, and runtime-checking rider-mcp-bridge.
Structure and working boundary are in [AGENTS.md](../../AGENTS.md).
User-facing explanation is in [README.md](../../README.md).

<!-- h:46920f -->
## Name the target first

Before verification, write down the following by name.

- The target Windows account
- The target Rider instance identifier
- The target project's base path
- The plugin version to install

Do not mix up a Rider instance and a project.
The proxy is one per instance.
The state file is logically one per instance.
With the signal folder set to `auto`, copies with the same file name and content are placed in each open project folder; with a folder specified, it is placed only there.
It is not per-project state, and the full project list is in the `project=` lines.
Build diagnostics and editor tools are separated per project.
Report built, installed, running, and verified separately.

<!-- h:30df63 -->
## Build

This repository has no Gradle wrapper.
First check whether the `gradle` command is on PATH.
In the 2026-12-18 check, on this PC `C:\Tools\gradle\bin\gradle.bat` was run directly and the JDK was at `C:\Tools\jdk`.
On another PC, check the actual locations.
The JVM target and Java source/target compatibility in `build.gradle.kts` are 25, so building needs JDK 25.
Kotlin 2.3.0 and the IntelliJ Platform Gradle Plugin 2.20.1 are pinned in `build.gradle.kts` and need no separate install.
In the 2026-12-18 check, this PC's Gradle was 9.2.1 and its JDK was Temurin 25.0.5.
Check the Rider version under *Help | About*.
The current `riderHome` value is this PC's installation path, so on another PC change it to the actual path or empty it.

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

<!-- h:a768ec -->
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

<!-- h:d6c8a7 -->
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
8. The auth header has the form `Authorization: Bearer <token>`; take the value from the state file's `token=` line.
   The project header has the form `IJ_MCP_SERVER_PROJECT_PATH: <project base path>`.
   Take the value from a `project=` line in the state file.
9. Compare the tool list against the README tool table and check that every tool in the table appears.
   The README tool table is the single source for the tool list.
10. Check that the instance, account, and pid in the `proxy_status()` result match the target.
    Also check that a call carrying an `Expect: 100-continue` header returns the same result as one without it, with no `502`.
    This is different from the `batch_call` `expect` argument.
11. Check relay authentication: the state file has a `token=` line, calls without the token header and with a wrong token get HTTP `401`, and only a call sending the state file token as an `Authorization: Bearer` header passes.
    After stopping, the `token=` line is gone, and after restarting the previous token is rejected.
    Never write the token value into logs or reports.
    Also check that the relay port is reachable only inside a trusted network.

To stop, create the stop signal file with the `stopSignal=` name.
After about 2 seconds, check that the state file says `port=stopped`.
Stopping with the `proxy_stop()` tool disconnects the agent's own MCP connection.
Use the start signal file to start it again.

<!-- h:fff363 -->
## Feature checks

With two projects open, check the following separately.

1. Build each project.
2. Call `get_build_diagnostics(targetProjectPath)` for each project.
3. Check that each result holds its own project's status and events.
4. Check that omitting the project argument returns the most recent build record.
   Plugin startup does not record diagnostics, so before any build it returns an empty object.
5. Check that naming a project with no diagnostics returns `error` JSON.

For editor tools, check the following.

1. Open a file with `open_at_line` and check the caret position.
   Omitting `column` means column 1.
2. Create a test bookmark list and add, list, update, and remove a bookmark.
3. When the test ends, remove the whole bookmark list.
4. Add, list, disable, and remove a test breakpoint.
5. With several projects open and `targetProjectPath` omitted, check that the project-list error comes back.

With two or more Rider instances running, check the following.

1. A separate state file appears per instance, and copies of the same instance have identical content.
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
13. Check that a step's `arguments` `targetProjectPath` selects that step's project.
14. Check that exceeding `timeoutSeconds` gives `timedOut=true`, later steps do not run, and the cancellation and `stillRunning` reporting matches the actual state.
15. Check that processes killed on timeout appear in `killedProcesses` and surviving processes appear in `survivingProcesses`.
16. Check that a non-finite `timeoutSeconds`, or one at or below 0 or above 86400, is rejected.
17. Check that nested `batch_call`, an unknown tool, and a tool turned off in Exposed Tools do not run through a batch call.
18. Check that a tool with an ambiguous short name runs only by its fully qualified name.
19. Check that the separate `MCP Log` tab in the **MCP Bridge** tool window, shown large, shows batch borders, start, each step, completion, and failures in the same format and colors as the WindowsMcpCs server console, and that step arguments are delimited as `key="value"` joined by ` | `.
    Also check failed and not-executed steps (`WARN`).
    With two projects open, check that one project's calls do not appear in the other project's `MCP Log`, and that one project's `Clear` does not empty the other project's log.
20. Check that single calls through the relay, built-in tools included, are logged with the `[tool]` label for start/completion/failure.
    Check that direct internal-port calls are not logged.
21. Check that a call whose project cannot be determined appears in every project's `MCP Log` and is not removed by one project's `Clear`.
    Also check the `[tool]` line for a `batch_call` through the relay and its `[batch]` step lines.

<!-- h:5e6161 -->
## Documentation checks

Pre-commit items live only in the [verification checklist](verification-checklist.md).
This section records only the Rider Problems inspection procedure.

1. Open the `rider-mcp-bridge-Docs.slnx` project in Rider under the restricted account `Muse`.
2. Open each of the 10 managed documents one at a time.
   They are `AGENTS.ko.md`, `AGENTS.md`, `README.ko.md`, `README.md`, `GenDocs/Agent/verification.ko.md`, `GenDocs/Agent/verification.md`, `GenDocs/Agent/verification-checklist.ko.md`, `GenDocs/Agent/verification-checklist.md`, `GenDocs/Agent/troubleshooting/rider-mcp-bridge.ko.md`, and `GenDocs/Agent/troubleshooting/rider-mcp-bridge.md`.
3. Each time a file opens, check that the File tab of the Problems window points at that file.
   Wait for analysis to finish, then read the warning list.
4. Fix table-format warnings by aligning the pipes manually to the cell widths.
5. Do not treat an empty result from `lint_files`, `get_file_problems`, or `get_project_problems` as proof that checking is done.
6. Report the warning count and content per file.
   Warnings not fixed and files not checked go in the remaining items, not hidden.

For confirmed Rider problems, their causes, and workarounds, follow [Rider Troubleshooting](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/Agent/troubleshooting/rider-troubleshooting.md) in muse-local-setup-log.
Symptom-by-symptom checks for this plugin live only in [Troubleshooting](troubleshooting/rider-mcp-bridge.md).

<!-- h:c23f2c -->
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
