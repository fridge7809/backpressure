package app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Pattern;

public final class Main {
    private static final Pattern NODE_ID = Pattern.compile("[0-9]{1,18}");
    private static final String ROUTE_USAGE = "route <graph.csv> <from> <to> [--metric distance|time] [--avoid <class>[,<class>...]]";
    private static final String PREPROCESS_USAGE = "preprocess <graph.csv> <out.ch>";
    private static final String QUERY_USAGE = "query <graph.ch> <from> <to> [--metric distance|time] [--avoid <class>[,<class>...]]";
    private static final String BATCH_USAGE = "query-batch <graph.ch> [--metric distance|time]";

    public static void main(String[] args) {
        PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), false, StandardCharsets.UTF_8);
        int code;
        try {
            run(args, out);
            code = 0;
        } catch (UsageException e) {
            System.err.println(e.getMessage());
            code = 2;
        } catch (InputException e) {
            System.err.println("error: " + e.getMessage());
            code = 1;
        }
        out.flush();
        System.exit(code);
    }

    private static void run(String[] args, PrintStream out) throws UsageException, InputException {
        if (args.length == 0) {
            throw new UsageException("usage: java -jar app.jar route|preprocess|query|query-batch ...");
        }
        switch (args[0]) {
            case "route" -> route(Options.parse(args, 1, true), out);
            case "preprocess" -> preprocess(Options.parse(args, 1, false), out);
            case "query" -> query(Options.parse(args, 1, true), out);
            case "query-batch" -> queryBatch(Options.parse(args, 1, false), out);
            default -> throw new UsageException("unknown command " + args[0]);
        }
    }

    private static void route(Options options, PrintStream out) throws UsageException, InputException {
        options.expectPositional(3, ROUTE_USAGE);
        long from = nodeId(options.positional().get(1));
        long to = nodeId(options.positional().get(2));
        RoadGraph graph = GraphCsv.read(Path.of(options.positional().get(0)));
        Adjacency adjacency = graph.adjacency(options.metric(), options.avoid());
        Route route = Dijkstra.shortestRoute(adjacency, node(graph, from), node(graph, to));
        out.print(RouteFormat.full(route, options.metric(), graph));
    }

    private static void preprocess(Options options, PrintStream out) throws UsageException, InputException {
        options.expectPositional(2, PREPROCESS_USAGE);
        RoadGraph graph = GraphCsv.read(Path.of(options.positional().get(0)));
        ChFile.build(graph).write(Path.of(options.positional().get(1)));
    }

    private static void query(Options options, PrintStream out) throws UsageException, InputException {
        options.expectPositional(3, QUERY_USAGE);
        long from = nodeId(options.positional().get(1));
        long to = nodeId(options.positional().get(2));
        ChFile ch = ChFile.read(Path.of(options.positional().get(0)));
        RoadGraph graph = ch.graph();
        int source = node(graph, from);
        int target = node(graph, to);
        Route route;
        if (options.avoid().isEmpty()) {
            route = new HierarchyQuery(ch.hierarchies().get(options.metric())).shortestRoute(source, target);
        } else {
            // A hierarchy is built for the whole network, so a filtered query searches the filtered graph directly.
            route = Dijkstra.shortestRoute(graph.adjacency(options.metric(), options.avoid()), source, target);
        }
        out.print(RouteFormat.full(route, options.metric(), graph));
    }

    private static void queryBatch(Options options, PrintStream out) throws UsageException, InputException {
        options.expectPositional(1, BATCH_USAGE);
        ChFile ch = ChFile.read(Path.of(options.positional().get(0)));
        RoadGraph graph = ch.graph();
        HierarchyQuery query = new HierarchyQuery(ch.hierarchies().get(options.metric()));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        try {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                line = line.strip();
                if (line.isEmpty()) {
                    continue;
                }
                String[] pair = line.split("\\s+");
                int source = pair.length == 2 ? lookup(graph, pair[0]) : -1;
                int target = pair.length == 2 ? lookup(graph, pair[1]) : -1;
                if (source < 0 || target < 0) {
                    result.append("error\n");
                } else {
                    result.append(RouteFormat.line(query.shortestRoute(source, target), graph)).append('\n');
                }
            }
        } catch (IOException e) {
            throw new InputException("cannot read stdin");
        }
        out.print(result);
    }

    private static long nodeId(String arg) throws UsageException {
        if (!NODE_ID.matcher(arg).matches()) {
            throw new UsageException("node id must be a non-negative integer, got '" + arg + "'");
        }
        return Long.parseLong(arg);
    }

    private static int node(RoadGraph graph, long id) throws InputException {
        int index = graph.indexOf(id);
        if (index < 0) {
            throw new InputException("unknown node " + id);
        }
        return index;
    }

    /** Index of a batch-line token, or -1 when it is not a known node id. */
    private static int lookup(RoadGraph graph, String token) {
        return NODE_ID.matcher(token).matches() ? graph.indexOf(Long.parseLong(token)) : -1;
    }
}
