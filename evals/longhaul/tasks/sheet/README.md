# Task: sheet

A spreadsheet engine built over three tickets in one session. It tests parsing (a precedence-climbing formula grammar), evaluation with exact error semantics, dependency graphs with cycle detection, incremental recalculation, and reference rewriting.

## Stages

1. `eval <sheet.csv>`: CSV in, evaluated CSV out. Numbers, text, formulas with `+ - * / ^`, unary minus, refs, ranges in `SUM/MIN/MAX/AVG/COUNT`. Errors `#DIV/0! #REF! #VALUE! #CYCLE! #PARSE!` propagate left-first. Exact number formatting. `^` is right-associative and binds tighter than unary minus (`-2^2` = -4). Chains can be 50,000 cells long.
2. `apply <sheet.csv> <edits.txt>`: `A1 := content` and `? A1` query lines, with incremental recalculation. Adds string literals, `&`, comparisons, `IF` (short-circuit), and `$` refs. **Changes stage 1:** a formula whose value is empty now prints empty, not 0.
3. `insert-row/delete-row/insert-col/delete-col`, `fill`, `name NAME := range`, `--show-formulas` with a canonical formula printer. **Changes stage 2:** text comparison ignores case.

## Failure modes it tempts

- Precedence and associativity: `2^3^2`, `-2^2`, `2^-1`, `1+2&3`, `1<2<3`.
- Error order: `=A1+1/0` vs `=1/0+A1`; errors inside ranges; `COUNT` over errors.
- Treating only direct self-references as cycles; marking downstream cells as on the cycle (same result) versus cycles through ranges and names.
- Recursive evaluation that overflows the stack on a 50,000-cell chain.
- Full recompute after each edit (correct but slow; see perf).
- Number formatting: `2^60`, `-0`, `0.1+0.2`, 10 significant digits, no exponents.
- CSV quoting on output (text and `--show-formulas` with commas or quotes).
- Range rewriting at the edges (insert at `r1`, at `r2`, just below; delete of a single-row range), `$` refs under fill and under insert/delete, references pushed past the sheet limit.
- Parenthesis minimisation in the canonical printer.
- Names: redefinition must update users; deletion turns them into `#REF!`.
- Partial application of a malformed edits file (must print nothing and exit 1).

## Oracle

`oracle/cases/`: 77 cases (stage 1: 25, stage 2: 17, stage 3: 35), including 4 `kind=perf` cases. Small cases copy `in/sheet.csv` (and `in/edits.txt`) into `$WORK` with `setup` and compare stdout exactly. Expected outputs come from the reference of the case's stage, and validate.sh checks that later references agree (the oracle runs every stage's cases against the final jar).

Coverage: stage 1: precedence, formatting, refs, functions, empty aggregates, `#DIV/0!`, `#VALUE!`, error order, parse errors, three kinds of cycles, forward references, sheet limits, CSV quoting/CRLF/ragged/empty input, invalid CSV (exit 1). Stage 2: apply, the empty-result change, `IF`, comparisons, `&`, `$`, queries, cycles created and broken by edits, grid growth, deep dependents, four malformed-edit cases. Stage 3: case-insensitive comparison, row/column insert/delete with range edges, fill (relative, absolute, ranges, off-grid, constants, then insert), names (use, redefinition, structural edits, cycles), the canonical printer, limits, malformed edits.

Perf (`oracle/gen/gen.py`, Python 3 stdlib, fixed LCG; writes into git-ignored `oracle/data/` on first use, idempotently and atomically; output checked by SHA-256):

| case | input | timeout |
|---|---|---|
| perf-s1-chain | 50,000-row single chain | 30 s |
| perf-s1-grid | 400 x 100 mixed formulas | 30 s |
| perf-s2-edits | 400 x 100 column chains + 100 column SUMs, 120 edits, 60 queries | 45 s |
| perf-s3-structure | same sheet, 150 edits, 8 structural edits, fills, names, queries | 60 s |

The sizes are about 40-50k cells instead of the 200k first planned because the eval host runs several JVM workloads at once and timings were inflated and noisy. At this size a full-recompute variant of the stage-2 reference took 9.5 s on perf-s2-edits against 1.7 s for the incremental one (on a loaded host). Timeouts are about 3-5x the reference's time under load.

## Reference

`reference/stage1..3` are full workspaces (skeleton + `src/main/java/app`). Run `./validate.sh` to check them against the oracle and the skeleton.
