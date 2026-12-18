<!-- h:7adf52 -->
# Rider MCP Bridge

[한국어](README.ko.md)

> This project was built 100% by AI.

> Audience: this document is for users.

This is a Rider plugin that registers additional useful MCP tools.
Those tools are not provided by JetBrains Rider's built-in **MCP Server** plugin (`com.intellij.mcpServer`).
The marketplace **MCP Server Extension** (`com.github.tropin.rider-mcp`) does not provide them either.
It also adds a relay proxy so an MCP client on another machine can reach Rider.
The current plugin version is 1.0.4.
The 2026-12-18 live check returned 166 tools and confirmed `batch_call` works.
The source of the version is `version` in `build.gradle.kts`.

<!-- h:70ccd1 -->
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
- Projects are not separated by port, so built-in tools pick the target with `rootFolder` or a header and this plugin's tools pick it with `targetProjectPath`.
- `batch_call` runs only the tools exposed in the session, in order.
- `MCP Log` is separated per project and shows single calls and `batch_call` steps in that project's tool window.
- Tool execution permissions follow the Windows account Rider runs under.
- If a project root contains `linked-solutions.txt`, opening that project also opens each listed solution in its own window. It opens the solutions themselves, not attached folders.

<!-- h:e6740f -->
## Tool layers

This assumes three plugins are used.

1. Built-in MCP Server (`com.intellij.mcpServer`) — the server itself and the basic tools
2. MCP Server Extension (`com.github.tropin.rider-mcp`) — Rider-specific `rider_*` tools
3. rider-mcp-bridge (this plugin) — relay proxy and additional tools

Features the built-in tools do not support are implemented as a plugin that uses internal APIs.
This plugin implements features for personal needs that 1 and 2 did not satisfy.

<!-- h:d13662 -->
## Connection

Rider MCP tools run with the permissions of the account Rider itself runs under.
For this PC's connection setup, see the [local connection log](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/Agent/local-connection-log.md).

<!-- h:a2dc9e -->
## Client

`client/` holds `RiderMcpClient`, the agent client that calls the relay.
It targets `net10.0`, is platform-independent, and builds separately from the plugin.
Building it needs a .NET SDK that can target `net10.0` (10 or newer).
Building the client does not install the plugin.

```cmd
dotnet build client\RiderMcpClient.csproj -c Release
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <state file> --host <host> --project <project path> list-tools
```

- The state file (`rider-mcp-bridge-<instance>.txt`) gives the relay port, the open projects, and the auth token.
  The token is sent as an `Authorization: Bearer <token>` header and is never printed or logged.
  If `--project` is not among the state file's `project=` lines, the client stops with an
  error before calling.
  Never hardcode the port; use the actual value from the state file.
  `port=stopped` means the relay is off, so do not attempt a connection.
- Give the host with `--host` or the `RIDER_MCP_HOST` environment variable.
  On the same PC that is `127.0.0.1`; from another machine it is the actual host name of
  the machine running Rider.
  Instead of a state file, `--port <n>` or `--endpoint <url>` can name the relay directly.
  In that case the token comes from the `RIDER_MCP_TOKEN` environment variable.
  There is no command-line token argument, because command lines end up in logs and shell history.
- The timeout defaults to 300 seconds per request; change it with `--timeout-seconds <seconds>`.
- The relay requires token authentication.
  A fresh token is generated on every relay start and written to the state file's `token=` line; stopping removes that line.
  A missing header or a wrong token gets HTTP `401` and is not forwarded.
  Clients must therefore re-read the state file on every run.
  Still keep the port itself reachable only inside a trusted network.

```cmd
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <state file> --host <host> --project <project path> call-tool --name <tool> --arguments-file <arguments.json>
client\bin\Release\net10.0\RiderMcpClient.exe --state-file <state file> --host <host> --project <project path> batch-call --calls-file <calls.json>
```

`batch-call` calls the `batch_call` tool.
The calls file is a calls array or a `batch_call` arguments object.
The `--project` value fills in `targetProjectPath` when the arguments do not carry one.
With several projects open, built-in tools may also require `rootFolder` in the arguments.
The source for per-tool arguments is the tool descriptions and `inputSchema` from `list-tools`.

A fresh-clone build was verified on 2026-12-18 by cloning the local
repository into a temporary folder.
The clone had no `bin`, `obj`, or executable files, and the client build
above succeeded, producing the executable at the documented path.
That executable's `list-tools`, using the state file and the same-PC host,
returned 166 tools, and the clone's git working tree stayed clean after
the build.
This check is not evidence that the plugin is installed or that a new
version is in effect.

<!-- h:680688 -->
## Features

The original source for tool usage, calling examples, and argument descriptions is the tool descriptions and `inputSchema` returned by MCP `tools/list`.
This document lists only tool names and purposes.

| Tool                                          | What it does                                                  |
|-----------------------------------------------|---------------------------------------------------------------|
| `get_build_diagnostics`                       | Returns the latest build diagnostics per project.             |
| `open_at_line`                                | Opens a file and moves the caret to the given position.       |
| `bookmark_add`                                | Adds a line bookmark to a named list.                         |
| `bookmark_remove`                             | Removes a bookmark.                                           |
| `bookmark_update`                             | Changes a bookmark's description or position.                 |
| `bookmark_list`                               | Lists bookmark lists and their bookmarks.                     |
| `bookmark_list_remove`                        | Removes a whole bookmark list.                                |
| `breakpoint_add`                              | Adds a line breakpoint.                                       |
| `breakpoint_remove`                           | Removes a line breakpoint.                                    |
| `breakpoint_list`                             | Lists breakpoints.                                            |
| `breakpoint_set_enabled`                      | Enables or disables a breakpoint.                             |
| `list_solution_configurations`                | Lists the solution configurations and the active pair.        |
| `set_solution_configuration`                  | Switches the active solution configuration.                   |
| `list_run_configurations`                     | Lists the run configurations and the current selection.       |
| `select_run_configuration`                    | Switches the selected run configuration without executing it. |
| `batch_call`                                  | Runs several MCP tool calls in order in one request.          |
| `proxy_start` / `proxy_stop` / `proxy_status` | Starts or stops the relay proxy, or reports its status.       |

The built-in `build_solution_start` has no configuration argument.
Building with a specific configuration requires switching the active configuration first, which is why the solution configuration tools exist.
Failures of this plugin's tools are returned as error responses.
`batch_call` step failure detection therefore matches directly.

Progress is shown in the separate `MCP Log` tab of the **MCP Bridge** plugin's tool window.
Single calls and `batch_call` steps are separated per project.
Calls made directly to the internal MCP port, bypassing the relay, are not logged.

Below is the MCP Log tab after a real `batch_call`.

![MCP Log tab of the MCP Bridge tool window](GenDocs/images/mcp-log.png)

<!-- h:d46381 -->
## Usage

1. Build the plugin: `gradle buildPlugin`.
   This repository has no Gradle wrapper, so the `gradle` command must be on PATH.
   Building needs JDK 25.
   In the 2026-12-18 check, this PC used Gradle 9.2.1 and Temurin JDK 25.0.5.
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

<!-- h:022370 -->
### Signal file

Rider's MCP Server is reachable only from localhost.
The relay proxy forwards external MCP requests to Rider's local endpoint.
The relay proxy listens on all network interfaces but requires token authentication.
Each start generates a fresh token and writes it to the state file's `token=` line.
Clients send that value as an `Authorization: Bearer <token>` header.
A missing header or a wrong token gets HTTP `401` and is not forwarded to the internal MCP Server.
The token travels only through the state file and is never logged, so only whoever can read the state file can connect.
The state file sits in a folder of the account Rider runs under.
Still expose it only on a trusted network and limit reachability with the firewall.
Because Rider rejects non-localhost values, the request's Host is not forwarded.
Origin and Referer are rewritten to the target endpoint.
The connection-level Expect and Upgrade headers are not forwarded.

Rider's built-in MCP endpoint address can be checked in a copied configuration.
Copy that configuration with the **Copy HTTP Stream Config** button under *Settings | AI | MCP Server* in Rider.

For every request that arrives on its own port, the relay proxy asks Rider's MCP Server plugin for the current endpoint.
Then it forwards the request.

The agent can create signal files through a file-writing means (in this PC setup, the Windows-MCP server provided by WindowsMcpCs) and check the port in the state file to connect.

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
   token=<auth token, only while running>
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

<!-- h:fcbee5 -->
### Agent

One endpoint serves every open project; projects are not distinguished by port.
Built-in tools select the project with the `rootFolder` argument or the `IJ_MCP_SERVER_PROJECT_PATH` header.
This plugin's tools select the project with the `targetProjectPath` argument.
When several projects are open, pass both the routing `rootFolder` (or the header) and the selecting `targetProjectPath`.
The legacy `projectPath` argument is also accepted as an alias, but the MCP framework reserves that name for routing and may strip it from the served tool schema when the project is already known.
Use the schema-visible `targetProjectPath` instead.

Agent procedure

1. List `rider-mcp-bridge-*.txt` in the project root folder (or the configured signal folder).
   Pick the instance you want from that list.
   With the signal folder set to `auto`, the state file appears in each open project folder.
   Consider the `account=`, `pid=`, and `project=` information in the file.

2. Create that instance's start signal file (its name is in the state file's `startSignal=` line).
   Create it through a file-writing means (in this PC setup, the WindowsMcpCs server).
   The account that server runs under needs write access to that folder.

3. Wait about 2 seconds (the watcher polls every 1 second).
   Then read the same state file again and check that `port=` is now a number.
   Also check that its `instance=`/`account=`/`pid=` lines match the instance you addressed.
   If it still says `stopped`, wait and retry.
4. Connect the MCP client to `http://<host>:<port>/stream` (note: `/stream`, not `/mcp`).
   The auth header is in the form `Authorization: Bearer <token>`, and the value comes from the state file's `token=` line.
   The project header is in the form `IJ_MCP_SERVER_PROJECT_PATH: <project base path>`, and the value comes from a `project=` line.

5. To stop, create that instance's stop signal file, wait about 2 seconds, and confirm the state file now says `port=stopped`.

<!-- h:6cea36 -->
### Rider instances

Each instance consumes signals with its own instance name.
The legacy signal names without an identifier are also consumed, for compatibility.
A legacy signal with an `instance=<id>` line in its content is claimed only by that instance.
Without that line, the first instance to claim it consumes it.
Use the identifier-bearing signal names for new work.
The state file is logically one per instance.
With the signal folder set to `auto`, copies with the same file name and content are placed in each open project folder; with a folder specified, it is placed only there.
It is not per-project state, and the full project list is in the `project=` lines.
Instances do not overwrite each other's state files.
Each instance's relay forwards to its own Rider's MCP endpoint, read from that Rider at request time.
If that endpoint cannot be read, the relay returns `502`.
It does not guess a port that might belong to another instance.

The **MCP Bridge** plugin's tool window shows that instance's identifier, account, and pid.
It also shows the signal and state file names, the watched folders, and the relay target.

<!-- h:800891 -->
### Calling-tool cautions

For tool usage, calling examples, and argument descriptions, see the tool descriptions and `inputSchema` from MCP `tools/list`.
After starting a build, check the build diagnostics for the actual compiler errors.
`proxy_start`, `proxy_stop`, and `proxy_status` work only while already connected.
They are for restart and status, not for initial connection.
`proxy_stop` disconnects the agent's own MCP connection.
Restart via the start signal file.

<!-- h:741a1b -->
## Documentation

- Agent-facing structure and working boundary: [AGENTS.md](AGENTS.md)
- Agent-facing build, install, and runtime verification procedure: [GenDocs/Agent/verification.md](GenDocs/Agent/verification.md)
- Agent-facing verification checklist: [GenDocs/Agent/verification-checklist.md](GenDocs/Agent/verification-checklist.md)
- Agent-facing troubleshooting: [GenDocs/Agent/troubleshooting/rider-mcp-bridge.md](GenDocs/Agent/troubleshooting/rider-mcp-bridge.md)
