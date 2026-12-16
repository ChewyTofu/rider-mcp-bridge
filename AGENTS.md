# AGENTS.md

[한국어](AGENTS.ko.md)

> This project was built 100% by AI.

## Common rules

- Follow the common documentation rules in [muse-local-setup-log AGENTS.md](https://github.com/ChewyTofu/muse-local-setup-log/blob/main/AGENTS.md).
- Locally, the same document is at `../../muse-local-setup-log/AGENTS.md`.
- Do not copy the common rules into this document.

## Project structure

- `README.ko.md` is the source and `README.md` is the English version, both at the repository root.
- Generated documents go in `GenDocs/` and troubleshooting documents in `GenDocs/troubleshooting/`.
- Keep Rider UI terms in English in Korean documents, such as tool window.
- Show calling conventions by example.
- Never describe an automatically attached header as making a project the default.
- The empty documentation solution is `rider-mcp-bridge-Docs.slnx`.
- Register each new Markdown document in its README links and in the Solution Items of `rider-mcp-bridge-Docs.slnx`.

## Working boundary

- Bump the plugin version on every build.
- Never hardcode the Relay port or the internal MCP endpoint.
- Fetch the real values from the instance state file and from Rider.
- Distinguish a Rider instance from a project inside it when verifying.
