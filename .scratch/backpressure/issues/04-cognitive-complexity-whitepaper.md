# 04: Cognitive complexity per the whitepaper

**What to build:** Cognitive complexity matches the SonarSource whitepaper (v1.7), and the definition of what counts as a method is fixed for every metric:
- Units are methods and constructors, including record compact constructors, of top-level, member, and inner classes.
- Static and instance initializers are units named `<clinit>` and `<init>`.
- Lambdas, anonymous classes, and local classes belong to the enclosing method and add one level of nesting.

Where the whitepaper and sonar-java disagree, the whitepaper wins:
- `switch` expressions score like `switch` statements: +1, and they raise nesting.
- Direct recursion scores +1. It is detected as a call inside the method with the same name and argument count. Indirect recursion is not detected.

A written definition document describes these rules.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Fixture tests reproduce the whitepaper's worked examples
- [ ] Examples that need indirect-recursion detection are listed as known differences
- [ ] An `if` inside a lambda or anonymous class adds to the enclosing method with +1 nesting, and that inner code never shows up as a separate unit
- [ ] Initializer blocks are reported as `<clinit>` and `<init>`
- [ ] A `switch` expression and the equivalent `switch` statement score the same
- [ ] The written definition document exists and matches the fixtures
