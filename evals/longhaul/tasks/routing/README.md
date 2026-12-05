# Task: routing

A road-routing CLI built over three tickets. Each stage runs in a fresh session. Tickets 2 and 3 are brownfield tickets: they describe the current tool, state each change against its current behaviour, and leave the rest to the code. Anything the oracle checks is either in the ticket or visible in the existing code (for example, `query` uses "the same output format as `route`").

1. **Dijkstra** (`stage1.md`): parse a directed weighted CSV graph (`from,to,distance_m`) with strict validation; `route <csv> <from> <to>` prints `distance N` / `path ...` or `unreachable`.
2. **Contraction hierarchies** (`stage2.md`): `preprocess <csv> <out.ch>` (node ordering, witness search, shortcuts, own file format) and `query <ch> <from> <to>` (bidirectional upward search plus shortcut unpacking), with output identical to `route`.
3. **Changing requirements** (`stage3.md`): a 5-column CSV (`time_s,road_class`) while old files still load (time = round(d / 13.9), class `primary`); `--metric distance|time` and `--avoid` on `route` and `query` (the first output line now names the metric); hierarchies for both metrics; Dijkstra fallback on the filtered graph for `--avoid`; and `query-batch` reading pairs from stdin.

## Failure modes it tempts

- Parsing: off-by-one line numbers, accepting `-5`, `2.5`, `+3` or a bad header, choking on `\r` or blank lines, ids above 2^31.
- Graph quirks: parallel edges (must take the cheapest), self-loops, zero-weight edges, a node whose only edge is a self-loop, start == end.
- CH correctness: missing shortcuts when the witness search is cut off, the wrong stopping criterion, broken unpacking (wrong middle node, reversed backward half), losing parallel-edge minima while contracting, and paths that have the right cost but are not real.
- Stage 3 change pressure: the 3-column path is easy to break while adding 5 columns; the metric must reach both hierarchies and the batch path; `--avoid` must bypass the hierarchy; option parsing must accept options before the positionals; the first output line changes from a fixed word to the metric name.
- Performance: a naive witness search, or keeping contracted nodes in the adjacency, makes preprocessing take minutes (the first draft of the reference did exactly this).

## Oracle

75 cases in `oracle/cases/` (26 stage 1, 18 stage 2, 31 stage 3). Expected costs come from an independent Python Dijkstra (`oracle/lib/routes.py`). A path need not be unique, so routes with ties are checked by `oracle/lib/check_route.py`, which verifies the cost line and that the path is a real path of that cost in the (metric-weighted, avoid-filtered) graph. Unique answers use `expected`.

- Stage 1: exact outputs on hand-made graphs (`oracle/data/small/`), ties on a grid, random medium graphs, one route on the large graph, malformed files (exit 1), unknown nodes (exit 1), and usage errors (exit 2).
- Stage 2: the same questions answered by `query` after `preprocess`, unreadable `.ch` files, and **perf** `s2-preprocess-large`.
- Stage 3: metric and avoid combinations on `route` and `query`, legacy-format time derivation (including a rounding case where truncation gives the wrong route), new malformed inputs, option errors, batch output (exact and checked), and **perf** `s3-preprocess-large` and `s3-batch-large` (500 random pairs, time metric).

Usage-error cases have a `setup` that first proves the jar answers a valid query, so the skeleton stub (which always exits 2) fails them. Each case runs `java -jar` once per command, so JVM start-up is part of every timing.

### Data and sizes

`oracle/gen/Gen.java` (run with `java Gen.java <dir>`, seeded) writes `oracle/data/large.csv` and `large-legacy.csv`: a jittered 150×150 street grid (22,500 nodes, about 83,000 edges) with missing and one-way streets, primary roads every 10th line, motorways every 50th, and 15 ferries. `oracle/gen/ensure-data.sh` creates them on first use (about 2 s, then a no-op); `validate.sh` and every case that needs them call it from `setup`. They are git-ignored by `oracle/data/.gitignore`. Small graphs are committed.

The graph was first planned at 300×300 (90k nodes) with 2,000 batch pairs. It was cut to 150×150 and 500 pairs because the eval host runs several Java-heavy workers at once, so timings were inflated and noisy. Perf timeouts are 120 s, roughly 10× the reference under that load.

`oracle/gen/make_cases.py` regenerates every case directory from one table (run `ensure-data.sh` first).

## Reference

`reference/stage1..3` are full workspaces (skeleton plus `src`). Sizes in Java lines: 356, 897, and 1135. The node ordering is lazy edge difference plus deleted neighbours plus level; witness searches are bounded by settled-node count (50 when simulating, 1000 when contracting); contracted nodes are removed from the working graph.

`./validate.sh` checks the CONTRACT.md rules: each reference passes every case up to its stage, fails some case of the next stage, and the skeleton fails everything.
