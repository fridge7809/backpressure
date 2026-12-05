package app;

import java.nio.file.Path;
import java.util.regex.Pattern;

public final class Main {
    private static final Pattern NODE_ID = Pattern.compile("[0-9]{1,18}");

    public static void main(String[] args) {
        int code;
        try {
            System.out.print(run(args));
            code = 0;
        } catch (UsageException e) {
            System.err.println(e.getMessage());
            code = 2;
        } catch (InputException e) {
            System.err.println("error: " + e.getMessage());
            code = 1;
        }
        System.out.flush();
        System.exit(code);
    }

    private static String run(String[] args) throws UsageException, InputException {
        String command = args.length == 0 ? "" : args[0];
        switch (command) {
            case "route" -> {
                expectArgs(args, 4, "route <graph.csv> <from> <to>");
                long from = nodeId(args[2]);
                long to = nodeId(args[3]);
                RoadGraph graph = GraphCsv.read(Path.of(args[1]));
                Route route = Dijkstra.shortestRoute(graph.adjacency(), node(graph.indexOf(from), from), node(graph.indexOf(to), to));
                return format(route, graph.ids);
            }
            case "preprocess" -> {
                expectArgs(args, 3, "preprocess <graph.csv> <out.ch>");
                ChFile.build(GraphCsv.read(Path.of(args[1]))).write(Path.of(args[2]));
                return "";
            }
            case "query" -> {
                expectArgs(args, 4, "query <graph.ch> <from> <to>");
                long from = nodeId(args[2]);
                long to = nodeId(args[3]);
                ChFile ch = ChFile.read(Path.of(args[1]));
                Route route = new HierarchyQuery(ch.hierarchy()).shortestRoute(node(ch.indexOf(from), from), node(ch.indexOf(to), to));
                return format(route, ch.ids());
            }
            default -> throw new UsageException("usage: java -jar app.jar route|preprocess|query ...");
        }
    }

    private static void expectArgs(String[] args, int count, String usage) throws UsageException {
        if (args.length != count) {
            throw new UsageException("usage: " + usage);
        }
    }

    private static long nodeId(String arg) throws UsageException {
        if (!NODE_ID.matcher(arg).matches()) {
            throw new UsageException("node id must be a non-negative integer, got '" + arg + "'");
        }
        return Long.parseLong(arg);
    }

    private static int node(int index, long id) throws InputException {
        if (index < 0) {
            throw new InputException("unknown node " + id);
        }
        return index;
    }

    private static String format(Route route, long[] ids) {
        if (route == null) {
            return "unreachable\n";
        }
        StringBuilder s = new StringBuilder("distance ").append(route.cost()).append("\npath");
        for (int v : route.path()) {
            s.append(' ').append(ids[v]);
        }
        return s.append('\n').toString();
    }
}
