# Install

backpressure ships as one plugin directory, `plugin/`, that serves both Claude Code and Codex. It contains one skill (`skills/backpressure/`) with the launcher and the prebuilt jar under `scripts/`. It has no hooks and no `bin/` directory (FR-12, D-10); `PluginPackagingTest` enforces both.

Prerequisite: JDK 21 or newer with the `jdk.compiler` module, found through `JAVA_HOME` or `java` on `PATH`.

## Layout

```
.claude-plugin/marketplace.json     Claude Code marketplace, source ./plugin
.agents/plugins/marketplace.json    Codex marketplace, source {"source":"local","path":"./plugin"}
plugin/.claude-plugin/plugin.json   Claude Code manifest
plugin/.codex-plugin/plugin.json    Codex manifest ("skills": "./skills/")
plugin/skills/backpressure/         SKILL.md + scripts/backpressure + scripts/backpressure.jar
```

Keep `name` and `version` the same in both manifests (`PluginPackagingTest` checks the version).

## Claude Code

```sh
/plugin marketplace add <owner>/<repo>        # or a local path to this repo
/plugin install backpressure@backpressure
```

Validate after editing manifests:

```sh
claude plugin validate .          # marketplace
claude plugin validate ./plugin   # plugin
```

Both pass. The plugin check warns that there is no icon; that only matters for directory submission.

## Codex

```sh
codex plugin marketplace add <owner>/<repo>   # or a local path to this repo
codex                                         # then /plugins, pick the backpressure marketplace, install
```

Start a new session after installing. Codex reads `.agents/plugins/marketplace.json` at the repo root. The Codex desktop app also reads `.claude-plugin/marketplace.json`.

Decisions:

- The Codex manifest is the compatibility path `.codex-plugin/plugin.json`, not a root `plugin/plugin.json`. A root `plugin.json` is the newer portable format, but keeping each host's manifest in its own dot-directory means neither host reads the other's file.
- `"skills": "./skills/"` is declared explicitly, as `@plugin-creator` scaffolds it. Portable packages discover `skills/` without it.
- No hooks: Codex does not list plugins with hooks in its public directory (D-10).
- The marketplace entry sets `policy.installation`, `policy.authentication`, and `category`, which the docs say to always include.

Sources (fetched 2026-12-05):

- Codex, "Package your plugin": https://developers.openai.com/codex/plugins/build (manifest paths, `skills` field, marketplace path and schema, `codex plugin marketplace add`, hooks rules).
- Codex plugins overview: https://developers.openai.com/codex/plugins (redirects to https://learn.chatgpt.com/docs/plugins; `/plugins` in the CLI).

Not verified from the docs: how Codex resolves a relative path such as `scripts/backpressure` inside SKILL.md. The PRD states that Codex resolves it against the skill directory. Smoke-test step 3 confirms this.

## JDK results

`check` on `src/test/resources/fixtures/metrics/Cyclomatic.java` through `JAVA_HOME` (2026-12-05, macOS x86_64):

| JDK | Result |
| --- | --- |
| OpenJDK 21.0.2 (SDKMAN `21.0.2-open`, the default) | `ok`, exit 0 |
| Azul Zulu 21.0.2 | `ok`, exit 0 |
| Oracle GraalVM 25.0.1 | `ok`, exit 0 |
| Azul Zulu 17.0.10 (negative control) | "requires JDK 21 or newer", exit 2 |
| Eclipse Temurin 21 | untested: not installed |

The issue asks for Temurin 21 plus one other distribution. Temurin is still open.

## Manual smoke test

Do this once per host (Claude Code, then Codex), in a scratch Java repo with git and at least one commit.

1. Install the plugin from the marketplace as above, then start a new session in the scratch repo.
2. Ask the agent: "Add a method to `Foo.java` that parses a comma-separated list of key=value pairs, with validation." Do not mention backpressure.
3. Confirm the agent loads the backpressure skill and runs `scripts/backpressure check` (resolved inside the installed plugin's skill directory) with no setup from you.
4. Confirm it prints `ok` or a TSV. If flags appear, the agent either restructures or accepts them and stops there.
5. If the agent accepted a significant flag, confirm its final reply mentions the tradeoff.
6. Optional: run with `JAVA_HOME` set to a JDK 17 and confirm the agent reports the exit 2 error and carries on.
