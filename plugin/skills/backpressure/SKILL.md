---
name: backpressure
description: Measure cognitive complexity of Java methods you changed. Use after editing .java files, before reporting the task done.
---

# backpressure (stub)

After editing Java files, run the launcher in this skill's `scripts/` directory on the files you changed:

```sh
<this skill's directory>/scripts/backpressure check path/to/Changed.java [more files...]
```

- `ok` (exit 0): nothing to report.
- Exit 1: a TSV with columns `file method line metric after threshold`. Treat a flag as a directional signal, not a target. Prefer early returns and flatter control flow if it reads better; do not split methods into many tiny helpers just to lower the number. A `skipped` row means the file did not parse; fix the compile error first.
- Exit 2: tool error (for example no JDK 21+). Report it and continue.
