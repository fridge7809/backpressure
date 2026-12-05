# 06: Config layering

**What to build:** Developers tune the tool with `java.util.Properties` files, read in this order, where each layer overrides the one below it:
1. `--config <path>`.
2. `backpressure.properties` in the repo's git dir. Local to the repo and never committed.
3. `~/.config/backpressure/backpressure.properties`.
4. Shipped defaults.

Config covers:
- Per-metric thresholds, dead bands, floors, and enable/disable switches.
- Fragmentation N and k (used by ticket 07).
- Per-path glob overrides that match repo-relative paths. An override can be more lenient or exclude a path.

Shipped defaults are Sonar-style absolutes (for example, cognitive 15) with fixed dead bands. `src/test/**` gets lenient defaults: length and exit count are disabled, and other thresholds are raised. These replace the hard-coded values from earlier tickets. A malformed config is a configuration error and exits 2.

**Blocked by:** 03

**Status:** ready-for-agent

- [ ] With `cognitive.threshold=25` in the repo-local config, a new method scoring 20 is not flagged. Deleting the file brings back the next layer's value
- [ ] `--config` overrides the repo-local file, and the repo-local file overrides the machine-wide file
- [ ] A `legacy/**` override applies only to paths in the current repo
- [ ] A disabled metric never flags
- [ ] Test sources get the lenient defaults
- [ ] A malformed config file exits 2 with a one-line error
