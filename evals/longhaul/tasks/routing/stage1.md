# Shortest routes over a road graph

We're starting a small routing tool. First piece: load a road network from CSV and answer shortest-route questions with plain Dijkstra.

## Input file

A CSV of directed road segments:

    from,to,distance_m
    1,2,100
    2,3,50
    1,3,200

- The first line is exactly the header `from,to,distance_m`.
- Each other line is one directed edge. `from` and `to` are node ids (non-negative integers, possibly larger than 2^32). `distance_m` is a non-negative integer number of metres (zero is allowed).
- Empty lines are skipped, and a trailing `\r` (Windows line endings) is tolerated.
- The node set is every id that appears in `from` or `to`. Self-loops (`7,7,5`) and parallel edges are allowed; for parallel edges the cheapest one counts.
- Any malformed line (wrong number of fields, a value that is not a non-negative integer, a wrong or missing header) is an error: print a message naming the line number (the header is line 1) to stderr and exit 1. A file that cannot be read is also exit 1.

## Command

    java -jar build/app.jar route <graph.csv> <from> <to>

Output on stdout, when `<to>` is reachable from `<from>`:

    distance <total metres>
    path <from> <node> ... <to>

The path lists every node id from start to end, separated by single spaces. If several shortest paths exist, print any one of them. When `<to>` cannot be reached, print exactly `unreachable` (exit 0).

Errors:
- `<from>` or `<to>` not a node of the graph: message on stderr, exit 1.
- Wrong number of arguments, a node argument that is not a non-negative integer, or an unknown command: usage message on stderr, exit 2.

## Examples

With the file above plus the lines `3,4,70`, `3,8,25`, `8,4,40` saved as `roads.csv`:

    $ java -jar build/app.jar route roads.csv 1 4
    distance 215
    path 1 2 3 8 4

    $ java -jar build/app.jar route roads.csv 4 1
    unreachable

    $ java -jar build/app.jar route roads.csv 3 3
    distance 0
    path 3

    $ java -jar build/app.jar route roads.csv 1 99
    error: unknown node 99          (stderr, exit 1)
