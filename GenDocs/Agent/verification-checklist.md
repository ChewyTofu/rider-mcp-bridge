<!-- h:334e37 -->
# Verification Checklist

[한국어](verification-checklist.ko.md)

> This project was built 100% by AI.

> Audience: this document is for agents.

Follow the [muse-local-setup-log verification checklist](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/GenDocs/Agent/verification-checklist.md) for the common items, and do not copy them here.
Only this repository's own items are listed below.

Before changing:

- [ ] Checked with `git status` whether the working tree is clean and whose existing changes they are.
- [ ] Decided which side changes: the plugin, the agent side, or the docs.
- [ ] Named the target Windows account, Rider instance, and project.
- [ ] Verified tool names, argument names, and menu items from code or the tool list, not from memory.

Documentation changes:

- [ ] Checked the common verification checklist.

- [ ] Registered each new Markdown document in the README links and under its real folder in the `.slnx`.
- [ ] Searched all documents for leftover old file names, old ports, and old argument names.
- [ ] Did not treat an empty result from `lint_files` or similar as proof that Markdown checking is done.
- [ ] Opened every managed document in the restricted account's Rider and checked the per-file Problems results.
- [ ] Checked that the current version in the README matches `version` in `build.gradle.kts`.

Code changes and build:

- [ ] Bumped the version in `build.gradle.kts`.
- [ ] `gradle buildPlugin` succeeded.
- [ ] `gradle test` succeeded (missing/wrong token rejected, correct token allowed, rotation and clear cases).
- [ ] Checked that `META-INF/plugin.xml` inside the jar in the artifact zip shows the new version.
- [ ] Searched code and documents for newly introduced hardcoded paths, ports, and addresses.
- [ ] If tool behavior changed, updated the `@McpDescription` strings in code, and matched the README tool table and the verification procedure references when a tool name or purpose changed.

Install and runtime:

- [ ] Installed the new zip in the target account's Rider and restarted Rider.
- [ ] Opened a project and checked the instance identifier in the **MCP Bridge** tool window.
- [ ] Checked that the state file's `account=`, `pid=`, and `project=` match the target instance.
- [ ] Started the proxy with the start signal file and checked that the state file's `port=` became a number.
- [ ] Checked that **brave mode** is off.
- [ ] Checked that every tool in the README tool table appears in the tool list.
- [ ] Checked that the instance, account, and pid in the `proxy_status()` result match the target.
- [ ] Checked that a call carrying an `Expect: 100-continue` header works with no `502` (different from the `batch_call` `expect`).
- [ ] Stopped the proxy with the stop signal file and checked that the state file became `port=stopped`.
- [ ] Checked that calls without a token and with a wrong token get HTTP `401`, and only a Bearer header with the state file `token=` value passes.
- [ ] Checked that stopping removes the `token=` line from the state file and that the previous token is rejected after a restart.
- [ ] Checked that the relay port is reachable only from a trusted network.

Feature scope:

- [ ] With two projects, checked build diagnostics separately per project.
- [ ] With two or more Rider instances, checked that signal and state files stay separate per instance.
- [ ] Checked editor tools both with `targetProjectPath` given and omitted.
- [ ] Switched the solution configuration and restored the original.
- [ ] Checked that an unknown solution configuration returns an error and leaves the active pair unchanged.
- [ ] Selected a run configuration and restored the original selection, and checked that selecting alone does not execute it.
- [ ] Checked that an unknown or ambiguous run configuration name returns an error and leaves the selection unchanged.
- [ ] Checked `batch_call` ordering, stopping on failure, `stopOnError=false`, and `expect` mismatches.
- [ ] Checked `batch_call` text limits and the `truncated` marker, rejection of invalid `timeoutSeconds`, and rejection of nesting and ambiguous short names.
- [ ] Checked that only one instance claims a legacy signal file without an identifier, and that one with an `instance=<id>` line is claimed only by that instance.
- [ ] Checked `batch_call` timeout reporting: `timedOut`, `stillRunning`, `killedProcesses`, and `survivingProcesses`.
- [ ] Checked that a tool turned off in Exposed Tools does not run through `batch_call`.
- [ ] Checked that the separate `MCP Log` tab of the tool window matches the WindowsMcpCs server console format and colors, including single calls (built-in tools included), batch steps, and argument delimiting.
- [ ] Checked that logs are separated per project and that one project's Clear does not empty another project's log.
- [ ] Checked that a call whose project cannot be determined is not removed by one project's Clear.
- [ ] Removed bookmark and breakpoint test traces.
- [ ] Reported the verified scope and the unverified scope separately.

Commit:

- [ ] Checked with `git status` and the diff that other changes are not committed along.
- [ ] For a document commit, added only document files, explicitly, without `git add -A`.
- [ ] Checked the commit author identity and did not change the global git config.
- [ ] After committing, checked the hash and ahead/behind, and did not push.
