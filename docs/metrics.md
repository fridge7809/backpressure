# Metric definitions

backpressure measures each unit (defined below) with the metrics in this document. Fixture tests in
`src/test/resources/fixtures/whitepaper/` (cognitive) and `src/test/resources/fixtures/metrics/` (the other five) encode these rules: each fixture lists its units in source
order with the expected values (`// expect <metric> <unit> <value>`).

## Units of measurement

One rule applies to every metric.

- A unit is a method or constructor with a body, including a record compact constructor, declared
  in a top-level, member, or inner class (also records, enums, and interfaces with default or
  static methods).
- A static initializer block is a unit named `<clinit>`. An instance initializer block is a unit
  named `<init>`.
- A unit name is the path of member classes below the top-level class, then the member name:
  `method`, `Inner.method`, `Inner.Deeper.method`. A constructor uses its class name, for example
  `Inner.Inner`, or `Point.Point` for a compact constructor.
- Lambdas, anonymous classes, and local classes belong to the enclosing unit. Their code adds to the
  enclosing unit with one extra level of nesting per lambda or class. They never appear as units.
- Abstract and native methods have no body and are not units. Field initializers are not units.

## Cognitive complexity

Follows G. Ann Campbell, "Cognitive Complexity", SonarSource whitepaper v1.7.

Increments of +1, plus the current nesting level ("structural" increments):

- `if` (the first `if` of a chain), the ternary operator `?:`
- `switch` statements and `switch` expressions
- `for`, enhanced `for`, `while`, `do while`
- `catch`

Increments of +1, without a nesting increment:

- `else if` and `else`
- `break` or `continue` to a label
- each sequence of like logical operators. A chain of `&&` and `||` (parentheses do not break the
  chain) is read in source order, and every change of operator starts a new sequence:
  `a && b && c` is +1, `a || b && c || d` is +3. A negation `!(...)` breaks the chain: `a && !(b && c)`
  is +2.
- direct recursion: a call to a method with the unit's own name and the same number of arguments
  (unqualified or `this.`-qualified). Overloads with a different argument count are not recursion.

The nesting level rises by one inside the bodies of `if`/`else if`/`else`, ternary branches,
`switch` cases, loops, `catch`, lambdas, and anonymous or local classes. `try` and `finally` add
nothing.

### Decisions where the whitepaper and sonar-java disagree

The whitepaper wins.

- A `switch` expression scores like a `switch` statement: +1 plus nesting, and it raises nesting for
  its cases. sonar-java does not.
- Direct recursion scores +1. sonar-java does not score recursion.

### Known differences from the whitepaper

- Indirect recursion (a cycle through other methods) is not detected; the whitepaper adds +1 for
  each method in the cycle. No worked example in the whitepaper depends on it.
- Recursion is matched by name and argument count without type resolution, so a call to an
  overload with the same arity (or to a same-named method on `this` of another class in a lambda)
  counts as recursion.
- The whitepaper examples in Appendix C are reconstructed in the fixtures; the control flow and the
  annotated increments match the paper, but identifiers may differ.

## Cyclomatic complexity

McCabe: 1 plus one for each decision point in the unit.

- `if` and `else if` (a plain `else` adds nothing)
- `for`, enhanced `for`, `while`, `do while`
- `catch`
- the ternary operator `?:`
- each `&&` and each `||` operator
- each `case` of a `switch` statement or expression that has code: an arrow (`->`) case, or a colon
  case with at least one statement. `case 3, 4:` counts once. An empty colon case that falls
  through adds nothing. `default` adds nothing, because it is the path that remains.

Lambdas and anonymous or local classes fold in under the unit rule: their decision points count
toward the enclosing unit, and the lambda or class itself adds nothing. (sonar-java counts each
lambda body separately; see D-11.)

## Max nesting depth

The deepest nesting level reached in the unit. The method body is depth 0. Each `if`, ternary,
`switch` (statement or expression), loop, and `catch` sits one level deeper than its context, and so
does each lambda, anonymous class, and local class. `else if` and `else` stay at the level of their
`if`. `try`, `finally`, and plain blocks add nothing. A unit without these constructs has depth 0;
a unit with one `if` has depth 1.

These are the same levels that drive the cognitive complexity nesting increment.

## Exit count

The number of `return` and `throw` statements in the unit itself. A `return` or `throw` inside a
lambda, anonymous class, or local class does not count: it leaves that code, not the unit, and it
may run later or never. `yield`, `break`, and `continue` are not exits.

## Length in statements

The number of statement nodes in the unit, counting nested statements, with these exceptions:
blocks `{ }`, empty statements `;`, labels (`label:` itself; the labeled statement counts), and
local class declarations do not count.

- Local variable declarations count, including those in a `for` initializer; each `for` update
  expression counts as one expression statement.
- Statements inside lambdas and anonymous or local classes count toward the unit, including field
  declarations in those classes. An expression lambda body (`x -> x + 1`) is not a statement.
- `switch` case labels are not statements; the statements under them count.

## Parameter count

The number of declared parameters. A varargs parameter counts as one. Initializers (`<clinit>`,
`<init>`) have 0. A record compact constructor has the record components as its (implicit)
parameters, as javac declares them. Lambda parameters do not count.

## Cost

All six metrics take two walks of the unit body: one for cognitive complexity, one for the other
structural metrics. Parameter count reads the declaration.

## Default rules

These are the shipped config defaults (`backpressure/config/defaults.properties`). Every value can be overridden per machine, per repo, or per path, and test sources get more lenient values; see [config.md](config.md). Thresholds follow the matching Sonar rules. The floor is half the threshold, rounded up.

| Metric | Threshold (new: flag when above) | Dead band (modified: minimum rise) | Floor (modified: minimum new value) | Source |
|---|---|---|---|---|
| cognitive | 15 | 5 | 8 | Sonar S3776 |
| cyclomatic | 10 | 3 | 5 | Sonar S1541 |
| nesting | 3 | 1 | 2 | Sonar S134 |
| exits | 3 | 2 | 2 | Sonar S1142 |
| length | 30 statements | 5 | 15 | Sonar S138 counts 75 lines; statements are denser |
| params | 7 | 2 | 4 | Sonar S107. A band of 2 keeps one added parameter on a modified method quiet (AC-5) |

## Fragmentation

A counter-signal to the metrics above (FR-5, D-3). Splitting a complex method into many tiny
single-use helpers lowers every per-method metric without making the code easier to read. The
fragmentation flag makes that visible. It is not a per-method metric, so it is not in the
`Metric` enum, has no threshold, dead band, or floor, and `calibrate` does not see it.

A **fragment** is a method that is all of the following:

- declared `private`,
- new: it has no base version (same pairing as for deltas, so a renamed method is new),
- called exactly once in the file, from a method other than itself,
- of cognitive complexity at most k (`fragmentation.maxCognitive`, default 3).

Calls are matched by simple name and argument count across the whole file (private methods are
only callable within their top-level class, so no type attribution is needed). Only unqualified
calls and `this.` calls count. A call inside a lambda, anonymous class, or local class belongs to
the enclosing method (the unit rule). A method reference (`this::h`) to a name disqualifies every
method of that name, since its call count is unknown. Two private methods with the same name and
argument count are ambiguous and never fragments. Reflection is ignored. Calls from field
initializers are not seen.

**Chains go to the top caller.** If `run` calls fragment `a` and `a` calls fragment `b`, both
count for `run`. The root is the first method up the chain that is not itself a fragment.
Attributing each fragment to its direct caller would let a split hide behind nesting (`run → a →
b → c` would never reach N at any one level), which is the failure mode this flag exists for.
A cycle of fragments has no root and is not counted.

A root with at least N fragments (`fragmentation.helpers`, default 5) is flagged, whether the
change is a refactor or brand-new code. The root itself need not be new or changed. The file is
only examined when at least one of its methods is in scope.

Output, one row per root, sorted after that method's metric rows:

```
A.java	run	2	fragmentation	6 helpers	>=5 helpers,cc<=3
```

In JSON: `"metric":"fragmentation","before":null,"after":6,"rule":">=5 helpers,cc<=3","flagged":true`.
A fragmentation flag always fires, so it sets exit code 1 and `--all` adds nothing.
