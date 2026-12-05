# 05: Remaining five metrics

**What to build:** `check` also computes cyclomatic complexity, max nesting depth, exit count (`return` + `throw`), length in statements, and parameter count per method. They use the same units rule as cognitive complexity (ticket 04), including folding lambdas and anonymous or local classes into the enclosing method. One exception: a `return` inside a lambda or inner class does not count toward the enclosing method's exit count. Each metric has a written definition and goes through the same threshold, delta, and flag pipeline. NPath is not implemented.

**Blocked by:** 04

**Status:** ready-for-agent

- [ ] Each metric has fixture tests that match its written definition
- [ ] A `return` inside a lambda does not raise the enclosing method's exit count
- [ ] A method can carry flags from several metrics, each on its own row
- [ ] The definitions document covers all six metrics
