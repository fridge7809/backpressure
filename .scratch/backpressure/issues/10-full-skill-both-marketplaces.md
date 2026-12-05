# 10: Full skill and both marketplaces

**What to build:** Write the final skill and package the plugin for both the Claude Code and Codex marketplaces, with no hooks and no `bin/` directory.

The skill's description triggers on writing or modifying Java code. The skill covers:
- When to run: after each commit-sized unit and before declaring a task done, never after every edit.
- That a flag is a prompt to look at the code, not a number to lower.
- The two allowed responses: restructure or accept.
- That codebase idioms win over metrics.
- The established-pattern escape hatch: match the pattern, accept the flag, and don't restructure code outside the task.
- The stop condition: `ok`, or every remaining flag is accepted.
- One short instruction to pass important tradeoffs back to the caller (a user or an orchestrator) in the agent's normal reply.

The skill contains no threshold numbers. It calls the launcher by a path relative to the skill directory.

**Blocked by:** 03, 07

**Status:** done-pending-human

- [x] The skill text contains no numeric thresholds
- [ ] Installed from the Claude Code marketplace, an agent runs `check` with no manual steps (needs human: install from the Claude Code marketplace and run `check`)
- [ ] Installed from the Codex marketplace, an agent runs `check` with no manual steps (smoke test for UJ-1) (needs human: install from the Codex marketplace and run `check`)
- [ ] Works on Temurin JDK 21 and at least one other distribution (needs human: Zulu 21 recorded in docs/install.md; Temurin 21 untested)
- [x] The plugin has no hooks and no `bin/` directory
