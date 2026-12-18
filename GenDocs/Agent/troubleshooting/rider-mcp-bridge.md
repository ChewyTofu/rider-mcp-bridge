<!-- h:40e2bb -->
# Troubleshooting

[한국어](rider-mcp-bridge.ko.md)

> This project was built 100% by AI.

> Audience: this document is for agents.

This document contains only causes and workarounds for verified symptoms.
The build, install, and runtime-check procedure is in the [verification procedure](../verification.md).
For Rider's own Markdown inspection problems, follow [Rider Troubleshooting](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/Agent/troubleshooting/rider-troubleshooting.md) in muse-local-setup-log.

| Symptom                                                                    | Check first                                                                                                                                                  |
|----------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------      |
| The `gradle` command is not found                                          | This repository has no wrapper. Check the Gradle executable path and PATH                                                                                    |
| Internal API classes are not found                                         | Check `riderHome` in `gradle.properties`, the Rider version, and the build-number range                                                                      |
| Installed, but no tool window                                              | Check that the account that installed it matches the running Rider's account, and that a project is open                                                     |
| No state file appears                                                      | Check that a project is open and that the signal folder is writable                                                                                          |
| `port=stopped` stays after creating the start signal                       | Check the instance identifier in the signal file name, the signal folder, and whether Rider is running                                                       |
| Connecting returns `502`                                                   | Check that MCP Server is on under *Settings \| AI \| MCP Server*. If the internal endpoint cannot be read, the proxy returns `502` instead of guessing       |
| A tool touches the wrong project                                           | Check that the header value and the `targetProjectPath` argument are the target project's base path                                                          |
| Build diagnostics are empty                                                | Check that the project was built in this Rider and that `targetProjectPath` is correct                                                                       |
| An old state file remains                                                  | Check whether `pid=` is alive. A dead pid means a force-killed Rider leftover                                                                                |
| The connection drops after `proxy_stop()`                                  | That is expected. Start it again with the start signal file                                                                                                  |
| No solution configurations are found                                       | Check whether the solution is still loading and whether the target project is a solution project                                                             |
| A run configuration name is ambiguous                                      | Compare the `type` values in `list_run_configurations`. With several entries of the same name, nothing is selected                                           |
| A tool is not found in `batch_call`                                        | Check whether that tool is exposed in this session. A tool turned off in Exposed Tools does not run through a batch call either                              |
| Work keeps running after a timeout                                         | Check the step's `stillRunning`, `stillRunningPossible`, and `survivingProcesses`. In-process work cannot be forced to stop                                  |

<!-- h:bd6ebb -->
## The `projectPath` argument is missing from a tool schema

Symptom: The argument that selects a project cannot be found in a tool schema.
The tool description explains how to select a project, but `projectPath` is not in the schema's argument list.

Cause: Rider's built-in MCP server reserves the name `projectPath` for project routing.
In a session that already knows its project, the built-in server removes that argument from tool schemas.
Declaring an argument with that name in the plugin does not keep it in the schema.

Workaround: The visible argument name is `targetProjectPath`.
To select a project, pass the target project's base path as `targetProjectPath`.
The old name `projectPath` is still accepted as an alias, so existing callers using that name keep working.

<!-- h:57fee1 -->
## Calls with an `Expect: 100-continue` header used to return `502`

Symptom: Only calls carrying an `Expect: 100-continue` header are dropped by the relay proxy with `502`.
Calls without the header work on the same instance and port.

Cause: The proxy forwarded every received header to the internal MCP endpoint.
Forwarding `Expect` after the body had already been read made the Java client reject it as a restricted header and killed the request.

Resolution: The proxy does not forward the connection-level `Expect` and `Upgrade` headers.
The 1.0.1 live check confirmed calls with an `Expect` header work without `502`.
