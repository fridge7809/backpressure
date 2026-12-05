# 01: Walking skeleton: `check <paths>` via plugin in Claude Code

**What to build:** An agent with the plugin installed locally in Claude Code can run `backpressure check <paths>` on explicit `.java` files and get either `ok` or a TSV list of methods whose cognitive complexity is above a hard-coded threshold. The plugin holds a stub skill, the prebuilt jar, and a launcher script in the skill's scripts directory. The launcher finds the jar by its own location (no plugin-root environment variable) and finds a JDK 21+ by checking `JAVA_HOME`, then `java` on `PATH`. It decides by Java feature version and the presence of `jdk.compiler`, never by vendor name. Parsing uses the javac Tree API with no third-party dependencies. Cognitive complexity can be a basic version here; ticket 04 makes it match the whitepaper.

**Blocked by:** None (can start immediately)

**Status:** done-pending-human

- [x] `check` on a file with no method above the threshold prints the single line `ok` and exits 0
- [x] `check` on a file with a method above the threshold prints a TSV header plus one row (file, method, line, metric, after, threshold) and exits 1
- [x] With no JDK 21+ found, the launcher prints one line naming the required version and exits 2
- [x] The launcher works no matter which directory it is invoked from
- [ ] The plugin installs locally in Claude Code, and an agent runs `check` through the stub skill with no manual steps (needs human: install the plugin in Claude Code and run `check` through the skill)
- [ ] The jar uses only `java.base` and `jdk.compiler` (needs human: confirm with `jdeps` on the built jar; no automated check)
