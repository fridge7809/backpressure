# Metric definitions

backpressure measures each unit (defined below) with the metrics in this document. Fixture tests in
`src/test/resources/fixtures/whitepaper/` encode these rules: each fixture lists its units in source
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

Added by issue 05.

## Max nesting depth

Added by issue 05.

## Exit count

Added by issue 05. A `return` inside a lambda or inner class does not count toward the enclosing
unit.

## Length in statements

Added by issue 05.

## Parameter count

Added by issue 05.

## Default rules

Hard-coded in `backpressure.rules.Rules.DEFAULT_TABLE` until config layering (ticket 06). Thresholds follow the matching Sonar rules. The floor is half the threshold, rounded up.

| Metric | Threshold (new: flag when above) | Dead band (modified: minimum rise) | Floor (modified: minimum new value) | Source |
|---|---|---|---|---|
| cognitive | 15 | 5 | 8 | Sonar S3776 |
| cyclomatic | 10 | 3 | 5 | Sonar S1541 |
| nesting | 3 | 1 | 2 | Sonar S134 |
| exits | 3 | 2 | 2 | Sonar S1142 |
| length | 30 statements | 5 | 15 | Sonar S138 counts 75 lines; statements are denser |
| params | 7 | 2 | 4 | Sonar S107. A band of 2 keeps one added parameter on a modified method quiet (AC-5) |
