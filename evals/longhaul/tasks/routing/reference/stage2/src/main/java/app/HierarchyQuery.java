package app;

import java.util.ArrayList;
import java.util.List;

/** Bidirectional upward search on a hierarchy. Reuses its buffers, so one instance serves many queries. */
final class HierarchyQuery {
    private final Hierarchy hierarchy;
    private final Side forward;
    private final Side backward;
    private int stamp;

    HierarchyQuery(Hierarchy hierarchy) {
        this.hierarchy = hierarchy;
        this.forward = new Side(hierarchy.forward, hierarchy.nodeCount());
        this.backward = new Side(hierarchy.backward, hierarchy.nodeCount());
    }

    /** Shortest route from source to target, or null when the target is unreachable. */
    Route shortestRoute(int source, int target) {
        stamp++;
        forward.start(source, stamp);
        backward.start(target, stamp);
        long best = Long.MAX_VALUE;
        int meet = -1;
        while (forward.canImprove(best) || backward.canImprove(best)) {
            Side side = forward.canImprove(best) ? forward : backward;
            Side other = side == forward ? backward : forward;
            int v = side.settleNext();
            if (v >= 0 && other.reached(v, stamp) && side.dist[v] + other.dist[v] < best) {
                best = side.dist[v] + other.dist[v];
                meet = v;
            }
        }
        if (meet < 0) {
            return null;
        }
        return new Route(best, unpackPath(meet));
    }

    private int[] unpackPath(int meet) {
        List<Integer> climb = new ArrayList<>();
        for (int v = meet; v >= 0; v = forward.parent[v]) {
            climb.add(v);
        }
        List<Integer> path = new ArrayList<>();
        path.add(climb.get(climb.size() - 1));
        for (int i = climb.size() - 2; i >= 0; i--) {
            int v = climb.get(i);
            unpack(forward.parent[v], v, hierarchy.forward.middle()[forward.parentEdge[v]], path);
        }
        for (int v = meet; backward.parent[v] >= 0; v = backward.parent[v]) {
            unpack(v, backward.parent[v], hierarchy.backward.middle()[backward.parentEdge[v]], path);
        }
        return path.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Appends the original nodes after {@code from} on the edge from->to that bypasses {@code middle}. */
    private void unpack(int from, int to, int middle, List<Integer> path) {
        if (middle < 0) {
            path.add(to);
            return;
        }
        int firstHalf = hierarchy.backward.find(middle, from);
        int secondHalf = hierarchy.forward.find(middle, to);
        unpack(from, middle, hierarchy.backward.middle()[firstHalf], path);
        unpack(middle, to, hierarchy.forward.middle()[secondHalf], path);
    }

    /** One direction of the search. Entries are valid only where {@code seen == stamp}. */
    private static final class Side {
        final Hierarchy.UpGraph graph;
        final long[] dist;
        final int[] parent;
        final int[] parentEdge;
        final int[] seen;
        final MinHeap heap = new MinHeap();
        int stamp;

        Side(Hierarchy.UpGraph graph, int n) {
            this.graph = graph;
            dist = new long[n];
            parent = new int[n];
            parentEdge = new int[n];
            seen = new int[n];
        }

        void start(int source, int stamp) {
            this.stamp = stamp;
            heap.clear();
            seen[source] = stamp;
            dist[source] = 0;
            parent[source] = -1;
            heap.push(0, source);
        }

        boolean reached(int v, int stamp) {
            return seen[v] == stamp;
        }

        boolean canImprove(long best) {
            return !heap.isEmpty() && heap.peekKey() < best;
        }

        /** Settles the next node and relaxes its edges; returns -1 for a stale heap entry. */
        int settleNext() {
            long d = heap.peekKey();
            int v = heap.peekNode();
            heap.pop();
            if (d > dist[v]) {
                return -1;
            }
            for (int i = graph.start()[v]; i < graph.start()[v + 1]; i++) {
                int w = graph.head()[i];
                long nd = d + graph.weight()[i];
                if (seen[w] != stamp || nd < dist[w]) {
                    seen[w] = stamp;
                    dist[w] = nd;
                    parent[w] = v;
                    parentEdge[w] = i;
                    heap.push(nd, w);
                }
            }
            return v;
        }
    }
}
