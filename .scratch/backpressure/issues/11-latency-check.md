# 11: Latency check (OQ-2)

**What to build:** Measure the wall-clock time of `check`, JVM startup included, on changes of ≤ 20 files in the internal repo on target laptops. If p95 is above 1.5 s, add an AppCDS archive to the plugin and measure again. Record the numbers and close OQ-2 in the PRD. Only escalate to a long-lived process or native-image if AppCDS isn't enough, and raise that with the team first. Parse files in parallel only if measurement shows a gain.

**Blocked by:** 05

**Status:** ready-for-agent

- [ ] p95 cold-start latency is measured and recorded with the method used (runs, machine, change size)
- [ ] Either NFR-1 is met with plain `java -jar`, or AppCDS is added and the new numbers are recorded
- [ ] OQ-2 in the PRD is resolved with the measured result
