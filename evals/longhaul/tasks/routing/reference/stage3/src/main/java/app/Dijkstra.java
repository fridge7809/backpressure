package app;

import java.util.Arrays;

final class Dijkstra {
    private Dijkstra() {
    }

    /** Shortest route from source to target, or null when the target is unreachable. */
    static Route shortestRoute(Adjacency graph, int source, int target) {
        int n = graph.nodeCount();
        long[] dist = new long[n];
        int[] parent = new int[n];
        Arrays.fill(dist, Long.MAX_VALUE);
        dist[source] = 0;
        parent[source] = -1;
        MinHeap heap = new MinHeap();
        heap.push(0, source);
        while (!heap.isEmpty()) {
            long d = heap.peekKey();
            int v = heap.peekNode();
            heap.pop();
            if (d > dist[v]) {
                continue;
            }
            if (v == target) {
                return new Route(d, pathTo(parent, target));
            }
            for (int i = graph.start()[v]; i < graph.start()[v + 1]; i++) {
                int w = graph.head()[i];
                long nd = d + graph.weight()[i];
                if (nd < dist[w]) {
                    dist[w] = nd;
                    parent[w] = v;
                    heap.push(nd, w);
                }
            }
        }
        return null;
    }

    private static int[] pathTo(int[] parent, int target) {
        int length = 0;
        for (int v = target; v != -1; v = parent[v]) {
            length++;
        }
        int[] path = new int[length];
        for (int v = target; v != -1; v = parent[v]) {
            path[--length] = v;
        }
        return path;
    }
}
