package app;

import java.util.Arrays;

/** Road network as an edge list over dense node indices; node ids are kept sorted for lookup. */
final class RoadGraph {
    final long[] ids;
    final int[] from;
    final int[] to;
    final int[] distance;

    RoadGraph(long[] ids, int[] from, int[] to, int[] distance) {
        this.ids = ids;
        this.from = from;
        this.to = to;
        this.distance = distance;
    }

    int nodeCount() {
        return ids.length;
    }

    int edgeCount() {
        return from.length;
    }

    /** Dense index of a node id, or -1 if the graph has no such node. */
    int indexOf(long id) {
        int i = Arrays.binarySearch(ids, id);
        return i >= 0 ? i : -1;
    }

    /** Forward adjacency weighted by distance, leaving out self-loops. */
    Adjacency adjacency() {
        int n = nodeCount();
        int[] start = new int[n + 1];
        for (int e = 0; e < edgeCount(); e++) {
            if (from[e] != to[e]) {
                start[from[e] + 1]++;
            }
        }
        for (int v = 0; v < n; v++) {
            start[v + 1] += start[v];
        }
        int[] fill = Arrays.copyOf(start, n);
        int[] head = new int[start[n]];
        int[] weight = new int[start[n]];
        for (int e = 0; e < edgeCount(); e++) {
            if (from[e] != to[e]) {
                int slot = fill[from[e]]++;
                head[slot] = to[e];
                weight[slot] = distance[e];
            }
        }
        return new Adjacency(start, head, weight);
    }
}
