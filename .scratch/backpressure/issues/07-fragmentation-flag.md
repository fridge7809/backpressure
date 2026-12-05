# 07: Fragmentation flag

**What to build:** `check` emits a fragmentation flag when a change adds at least N new private helper methods to one calling method, each called exactly once and each with cognitive complexity ≤ k. It applies to refactors and to new code alike. Callers are counted by name and argument count within the same file. Reflection is ignored. The flag names the calling method and the helper count. N and k come from config.

**Blocked by:** 03, 06

**Status:** ready-for-agent

- [ ] Splitting a method with cognitive complexity 20 into 6 private helpers, each called once with complexity ≤ 3, produces a fragmentation flag naming the original method and "6 helpers" (AC-6)
- [ ] The same shape in brand-new code is also flagged
- [ ] Helpers called twice, or with complexity > k, don't count toward N
- [ ] An overload with a different argument count isn't counted as a caller of the helper
- [ ] Changing N or k in config changes when the flag fires
