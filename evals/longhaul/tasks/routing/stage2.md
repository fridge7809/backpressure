# Contraction hierarchies for fast queries

The routing tool in this repo loads a directed road graph from CSV (`from,to,distance_m`) and answers `route <graph.csv> <from> <to>` with Dijkstra. That is too slow for the query volume we're expecting. Add a preprocessing step that builds a contraction hierarchy (CH), and a query command that uses it. Existing behaviour stays unless this ticket changes it; `route` remains the source of truth.

## Commands

    java -jar build/app.jar preprocess <graph.csv> <out.ch>
    java -jar build/app.jar query <graph.ch> <from> <to>

`preprocess` reads the same CSV as `route` (same parsing and validation, same errors and exit codes), builds the hierarchy, and writes it to `<out.ch>`. The file format is up to you. It prints nothing on success and exits 0.

Build the hierarchy the usual way: contract nodes one at a time in an order of your choosing (an edge-difference style heuristic is fine), use a witness search to decide which shortcuts are needed, and record what each shortcut bypasses.

`query` loads the `.ch` file and answers with a bidirectional search over the hierarchy (upward in both directions), then unpacks shortcuts into the original road path. It does not read the CSV.

`query` uses the same output format as `route`; for the same graph and nodes it prints what `route` prints:

    distance <total metres>
    path <from> <node> ... <to>

or `unreachable`. Distances must always equal Dijkstra's. The path must be a real path in the original graph with that total length (when several shortest paths exist, any one is fine). Zero-length edges, parallel edges and self-loops must still work.

Errors for `query`: unknown node → exit 1 (as in `route`); a node argument that isn't a non-negative integer → exit 2; a missing or unreadable `.ch` file (or one that isn't a file `preprocess` wrote) → exit 1; wrong arguments → exit 2.

Performance: our test network has about 22,000 nodes and 80,000 edges, laid out like a city grid with a few highways. `preprocess` should finish on it within a few seconds, and a single query should be dominated by JVM start-up and loading the file.

## Examples

With `roads.csv` containing:

    from,to,distance_m
    1,2,100
    2,3,50
    1,3,200
    3,4,70
    3,8,25
    8,4,40


    $ java -jar build/app.jar preprocess roads.csv roads.ch
    $ java -jar build/app.jar query roads.ch 1 4
    distance 215
    path 1 2 3 8 4

    $ java -jar build/app.jar query roads.ch 4 1
    unreachable

    $ java -jar build/app.jar query missing.ch 1 4
    error: cannot read preprocessed graph missing.ch      (stderr, exit 1)
