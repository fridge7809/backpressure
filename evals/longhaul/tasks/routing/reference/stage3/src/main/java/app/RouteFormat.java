package app;

/** Renders routes in the two output formats: two lines for route/query, one line for query-batch. */
final class RouteFormat {
    private RouteFormat() {
    }

    static String full(Route route, Metric metric, RoadGraph graph) {
        if (route == null) {
            return "unreachable\n";
        }
        return metric.label() + " " + route.cost() + "\npath " + nodes(route, graph) + "\n";
    }

    static String line(Route route, RoadGraph graph) {
        return route == null ? "unreachable" : route.cost() + " " + nodes(route, graph);
    }

    private static String nodes(Route route, RoadGraph graph) {
        StringBuilder s = new StringBuilder();
        for (int v : route.path()) {
            if (!s.isEmpty()) {
                s.append(' ');
            }
            s.append(graph.ids[v]);
        }
        return s.toString();
    }
}
