---
name: backpressure
description: Structural check for Java code you write or modify. Use when writing or changing .java files, after each commit-sized unit and before declaring the task done.
---

# backpressure

The launcher path is relative to this skill's directory. Run it with the repository as the working directory:

```sh
scripts/backpressure check               # methods you changed vs HEAD
scripts/backpressure check --base main   # methods changed on the branch since it left main
```

## When to run

After each commit-sized unit of work, and always before declaring the task done. Mid-edit runs only measure half-finished code, so wait for a coherent unit.

## Reading the output

- `ok`, exit 0: done.
- Exit 1: a TSV with `file method line metric change rule`. `change` is `10→25` for a modified method (before→after) or a bare value for a new one. `rule` is the rule that fired.
- A `skipped` row: the file does not parse. Fix the compile error first, then rerun.
- Exit 2: tool error (for example no JDK 21+). Report it to your caller and carry on with the task.

## Responding to a flag

A flag is a prompt to look at the code, not a number to lower. Read the method and choose one of two responses:

- **Restructure**, when a clearer shape exists: early returns, a flatter condition, a well-named extraction that a reader would want.
- **Accept**, when the code is already the clearest form for what it does.

Codebase idioms win over metrics. When your change extends an established pattern in the surrounding code (a long switch of handlers, a settled god-object method), match the pattern and accept the flag as "established pattern". Keep restructuring inside the task's scope.

The `fragmentation` flag is the counter-pressure: it fires when one method's work is scattered across many tiny single-use private helpers. Fold helpers back where the split hurts reading.

Stop when `check` prints `ok`, or when you have accepted every remaining flag.

## Tradeoffs

In your normal reply, tell your caller (the user or orchestrating agent) about any important tradeoff you made, such as accepting added complexity for performance, an established pattern, or task scope.
