# 03: Baseline deltas

**What to build:** `check` compares each modified method with its own previous version, read from the base revision. A method's identity is its enclosing class path plus its name. When there are several overloads, it is paired with the base overload whose parameter list is closest. A method with no plausible match, including a renamed one, is new. New methods are checked against absolute thresholds. A modified method is flagged only when its increase is at least the dead band **and** its new value is at least the floor (by default, half the threshold). Decreases are never reported. Flags on modified methods show `before→after`. If the base version of a file can't be parsed, every method in that file is treated as new, and the output includes one note saying so. Dead bands and floors can be hard-coded defaults until ticket 06.

**Blocked by:** 02

**Status:** done

- [x] Cognitive complexity 10→25 is flagged and shows `10→25`
- [x] 40→41 under the default dead band produces no output
- [x] A god-object method that gains a parameter and goes 80→81 produces no flag (AC-5, tool side)
- [x] A tiny method going 2→8 stays quiet because of the floor
- [x] A method whose complexity decreases never appears
- [x] Changing one of two overloads is paired with the right base overload
- [x] A renamed method is evaluated as new
- [x] An unparseable base version leads to "treat as new" plus one note
