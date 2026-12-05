# 12: Eval runner

**What to build:** An internal runner, not shipped in the plugin, that drives Claude Code headless on the internal eval task set with and without the plugin. It uses a pinned config file so results are deterministic across machines. From the run transcripts it measures:
- SM-4: the share of tasks that run `check` before completion.
- CM-3: the flag acceptance rate, meaning the flags still printed by the final `check` divided by the distinct flags printed during the task.

It produces anonymized with/without diff pairs for blinded human review (AC-1). It includes a god-object task (AC-5). It can optionally run a Stop-hook variant as an experiment. It depends on the outside set of 20+ representative internal tasks.

**Blocked by:** 10

**Status:** ready-for-agent

- [ ] One command runs the task set in both arms and writes results
- [ ] SM-4 and CM-3 are reported per run
- [ ] Diff pairs are exported without labels saying which arm produced them
- [ ] The god-object task checks that the agent did not restructure code outside the task
- [ ] Runs use the pinned config, not the machine's local config
