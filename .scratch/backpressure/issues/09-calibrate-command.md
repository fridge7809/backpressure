# 09: `calibrate` command

**What to build:** A developer runs `backpressure calibrate [paths]` in a repo. It scans all Java sources, prints p50, p75, p90, p95, and max for each metric, and writes suggested thresholds (p90) to the repo-local config file in the git dir. Dead bands are not suggested; they stay at the shipped values. A later `check` in that repo uses the new file.

**Blocked by:** 05, 06

**Status:** ready-for-agent

- [ ] `calibrate` prints a distribution table covering all six metrics
- [ ] It writes a valid properties file to the repo-local config location
- [ ] A later `check` picks up the calibrated thresholds
- [ ] Default excludes and path overrides are respected during the scan
- [ ] It finishes in ≤ 60 s on a ~1M LOC repo, or the measured time is recorded
