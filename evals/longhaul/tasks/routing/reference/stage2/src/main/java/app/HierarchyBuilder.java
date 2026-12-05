package app;

/**
 * Builds a contraction hierarchy: nodes are contracted in order of a lazily updated edge-difference
 * priority, and a bounded witness search decides which shortcuts are needed.
 */
final class HierarchyBuilder {
    private static final int SIMULATED_SETTLE_LIMIT = 50;
    private static final int CONTRACTION_SETTLE_LIMIT = 1000;

    private final int n;
    private final EdgeList[] out;
    private final EdgeList[] in;
    private final boolean[] contracted;
    private final int[] contractedNeighbors;
    private final int[] level;
    private final Hierarchy.Builder forward;
    private final Hierarchy.Builder backward;

    private final long[] witnessDist;
    private final int[] witnessStamp;
    private int stamp;
    private final MinHeap witnessHeap = new MinHeap();

    private HierarchyBuilder(Adjacency graph) {
        n = graph.nodeCount();
        out = new EdgeList[n];
        in = new EdgeList[n];
        for (int v = 0; v < n; v++) {
            out[v] = new EdgeList();
            in[v] = new EdgeList();
        }
        for (int v = 0; v < n; v++) {
            for (int i = graph.start()[v]; i < graph.start()[v + 1]; i++) {
                addEdge(v, graph.head()[i], graph.weight()[i], -1);
            }
        }
        contracted = new boolean[n];
        contractedNeighbors = new int[n];
        level = new int[n];
        forward = new Hierarchy.Builder(n);
        backward = new Hierarchy.Builder(n);
        witnessDist = new long[n];
        witnessStamp = new int[n];
    }

    static Hierarchy build(Adjacency graph) {
        return new HierarchyBuilder(graph).contractAll();
    }

    private Hierarchy contractAll() {
        int[] priority = new int[n];
        MinHeap queue = new MinHeap();
        for (int v = 0; v < n; v++) {
            priority[v] = priority(v);
            queue.push(priority[v], v);
        }
        while (!queue.isEmpty()) {
            int v = queue.peekNode();
            long key = queue.peekKey();
            queue.pop();
            if (contracted[v] || key != priority[v]) {
                continue;
            }
            int updated = priority(v);
            if (!queue.isEmpty() && updated > queue.peekKey()) {
                priority[v] = updated;
                queue.push(updated, v);
                continue;
            }
            contract(v, false);
            removeFromGraph(v);
            for (EdgeList list : new EdgeList[] {out[v], in[v]}) {
                for (int i = 0; i < list.size; i++) {
                    int w = list.node[i];
                    contractedNeighbors[w]++;
                    level[w] = Math.max(level[w], level[v] + 1);
                }
            }
        }
        return new Hierarchy(forward.build(), backward.build());
    }

    private int priority(int v) {
        int degree = out[v].size + in[v].size;
        return 2 * (contract(v, true) - degree) + contractedNeighbors[v] + level[v];
    }

    /** Adds (or, when simulating, only counts) the shortcuts needed to remove v from the graph. */
    private int contract(int v, boolean simulate) {
        int shortcuts = 0;
        EdgeList incoming = in[v];
        EdgeList outgoing = out[v];
        for (int i = 0; i < incoming.size; i++) {
            int u = incoming.node[i];
            long viaLimit = -1;
            for (int j = 0; j < outgoing.size; j++) {
                int x = outgoing.node[j];
                if (x != u) {
                    viaLimit = Math.max(viaLimit, (long) incoming.weight[i] + outgoing.weight[j]);
                }
            }
            if (viaLimit < 0) {
                continue;
            }
            witnessSearch(u, v, viaLimit, simulate ? SIMULATED_SETTLE_LIMIT : CONTRACTION_SETTLE_LIMIT);
            for (int j = 0; j < outgoing.size; j++) {
                int x = outgoing.node[j];
                if (x == u) {
                    continue;
                }
                long via = (long) incoming.weight[i] + outgoing.weight[j];
                if (witnessDistance(x) > via) {
                    shortcuts++;
                    if (!simulate) {
                        addEdge(u, x, (int) via, v);
                    }
                }
            }
        }
        return shortcuts;
    }

    /** Bounded Dijkstra from source that ignores the node being contracted. */
    private void witnessSearch(int source, int skip, long limit, int settleLimit) {
        stamp++;
        witnessHeap.clear();
        witnessStamp[source] = stamp;
        witnessDist[source] = 0;
        witnessHeap.push(0, source);
        int settled = 0;
        while (!witnessHeap.isEmpty() && settled < settleLimit) {
            long d = witnessHeap.peekKey();
            int v = witnessHeap.peekNode();
            witnessHeap.pop();
            if (d > witnessDist[v]) {
                continue;
            }
            if (d > limit) {
                break;
            }
            settled++;
            EdgeList edges = out[v];
            for (int i = 0; i < edges.size; i++) {
                int w = edges.node[i];
                if (w == skip) {
                    continue;
                }
                long nd = d + edges.weight[i];
                if (witnessStamp[w] != stamp || nd < witnessDist[w]) {
                    witnessStamp[w] = stamp;
                    witnessDist[w] = nd;
                    witnessHeap.push(nd, w);
                }
            }
        }
    }

    private long witnessDistance(int v) {
        return witnessStamp[v] == stamp ? witnessDist[v] : Long.MAX_VALUE;
    }

    private void addEdge(int from, int to, int weight, int middle) {
        out[from].put(to, weight, middle);
        in[to].put(from, weight, middle);
    }

    /**
     * Moves v's remaining edges into the hierarchy. Every neighbour left is contracted later and so
     * ranks higher: out-edges climb forward from v, in-edges climb backward from v.
     */
    private void removeFromGraph(int v) {
        contracted[v] = true;
        for (int i = 0; i < out[v].size; i++) {
            forward.add(v, out[v].node[i], out[v].weight[i], out[v].middle[i]);
            in[out[v].node[i]].remove(v);
        }
        for (int i = 0; i < in[v].size; i++) {
            backward.add(v, in[v].node[i], in[v].weight[i], in[v].middle[i]);
            out[in[v].node[i]].remove(v);
        }
    }

    /** Growable edge list holding at most one edge per neighbour (the cheapest). */
    private static final class EdgeList {
        int[] node = new int[4];
        int[] weight = new int[4];
        int[] middle = new int[4];
        int size;

        void put(int to, int w, int mid) {
            for (int i = 0; i < size; i++) {
                if (node[i] == to) {
                    if (w < weight[i]) {
                        weight[i] = w;
                        middle[i] = mid;
                    }
                    return;
                }
            }
            if (size == node.length) {
                node = java.util.Arrays.copyOf(node, size * 2);
                weight = java.util.Arrays.copyOf(weight, size * 2);
                middle = java.util.Arrays.copyOf(middle, size * 2);
            }
            node[size] = to;
            weight[size] = w;
            middle[size] = mid;
            size++;
        }

        void remove(int to) {
            for (int i = 0; i < size; i++) {
                if (node[i] == to) {
                    size--;
                    node[i] = node[size];
                    weight[i] = weight[size];
                    middle[i] = middle[size];
                    return;
                }
            }
        }
    }
}
