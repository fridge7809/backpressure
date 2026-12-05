# Travel time, road classes and batch queries

The routing tool in this repo reads a directed road graph from a CSV with header `from,to,distance_m`. `route` answers shortest-distance questions with Dijkstra, `preprocess` builds a contraction hierarchy file, and `query` answers from that file. Product now wants fastest routes, not only shortest ones, and the ability to avoid kinds of road; the data team is also adding columns to the CSV. Existing behaviour stays unless this ticket changes it.

## New CSV format

    from,to,distance_m,time_s,road_class
    1,2,1000,40,motorway
    2,3,1000,40,motorway
    1,5,300,30,primary
    5,3,800,80,primary

- Header is exactly `from,to,distance_m,time_s,road_class`. `time_s` is a non-negative integer number of seconds. `road_class` is one of `motorway`, `primary`, `residential`, `ferry`; anything else is a malformed line (exit 1, naming the line).
- Old three-column files (header `from,to,distance_m`) must keep loading. For them, `time_s` is `distance_m / 13.9` rounded to the nearest integer (halves round up), and every edge is `primary`.
- Every line must have the number of fields its header promises; a mix is a malformed line.
- The existing parsing rules apply to both formats (header on line 1, error messages naming the line, exit 1 for malformed lines). With parallel edges, the cheapest edge for the chosen metric among those not avoided counts.

## Options for `route` and `query`

    java -jar build/app.jar route <graph.csv> <from> <to> [--metric distance|time] [--avoid <class>[,<class>...]]
    java -jar build/app.jar query <graph.ch> <from> <to> [--metric distance|time] [--avoid <class>[,<class>...]]

- `--metric` chooses what is minimised: `distance` (the default, `distance_m`) or `time` (`time_s`).
- `--avoid` takes a comma-separated list of road classes; edges of those classes are not used.
- Options may appear anywhere after the command name, before or after the positional arguments.
- An unknown metric, an unknown road class in `--avoid`, a missing option value or an unknown option is a usage error (exit 2).

Today the first output line is always `distance <total>`. From now on it names the metric:

    distance <total metres>          or          time <total seconds>
    path <from> <node> ... <to>

`unreachable` is unchanged, and output without `--metric` stays exactly as it is today.

`preprocess` currently builds one distance hierarchy. It must now build hierarchies for both metrics into the one `.ch` file. A hierarchy can't honour `--avoid` in general, so `query` with `--avoid` should answer with Dijkstra on the filtered graph (so the `.ch` file has to carry what that needs). Without `--avoid`, `query` uses the hierarchy for the chosen metric. Results must always match `route` (same cost; any valid shortest path).

## Batch queries

    java -jar build/app.jar query-batch <graph.ch> [--metric distance|time]

Reads `<from> <to>` pairs from stdin, one pair per line, separated by whitespace, and prints one line per pair, in order:

- `<cost> <from> <node> ... <to>` (the cost, then the path, single spaces), or
- `unreachable`, or
- `error` when the line isn't two non-negative integers or names a node that isn't in the graph. Processing continues with the next line.

Empty lines are skipped and produce no output. The exit code is 0 unless the `.ch` file can't be read (exit 1) or the arguments are wrong (exit 2). This is the throughput path: load once, then answer hundreds of queries quickly with the hierarchy.

## Examples

With the full sample network (the four lines above plus `1,4,600,60,residential`, `4,3,600,60,residential`, `3,6,2000,900,ferry`, `6,7,10,1,residential`, `3,8,5000,300,primary`, `8,7,5000,300,primary`) saved as `roads.csv` and preprocessed to `roads.ch`:

    $ java -jar build/app.jar route roads.csv 1 7
    distance 3110
    path 1 5 3 6 7

    $ java -jar build/app.jar query roads.ch 1 7 --metric time
    time 680
    path 1 2 3 8 7

    $ java -jar build/app.jar route roads.csv 1 7 --metric time --avoid motorway,ferry
    time 710
    path 1 5 3 8 7

    $ printf '1 3\n7 1\n1 99\n3 3\n' | java -jar build/app.jar query-batch roads.ch --metric time
    80 1 2 3
    unreachable
    error
    0 3
