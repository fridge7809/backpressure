package app;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;

/** Road network as an edge list over dense node indices; node ids are kept sorted for lookup. */
final class RoadGraph {
    final long[] ids;
    final int[] from;
    final int[] to;
    final int[] distance;
    final int[] time;
    final RoadClass[] roadClass;

    RoadGraph(long[] ids, int[] from, int[] to, int[] distance, int[] time, RoadClass[] roadClass) {
        this.ids = ids;
        this.from = from;
        this.to = to;
        this.distance = distance;
        this.time = time;
        this.roadClass = roadClass;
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

    int weight(int edge, Metric metric) {
        return metric == Metric.DISTANCE ? distance[edge] : time[edge];
    }

    /** Forward adjacency for one metric, leaving out self-loops and edges of avoided classes. */
    Adjacency adjacency(Metric metric, Set<RoadClass> avoid) {
        int n = nodeCount();
        int[] start = new int[n + 1];
        for (int e = 0; e < edgeCount(); e++) {
            if (usable(e, avoid)) {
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
            if (usable(e, avoid)) {
                int slot = fill[from[e]]++;
                head[slot] = to[e];
                weight[slot] = weight(e, metric);
            }
        }
        return new Adjacency(start, head, weight);
    }

    private boolean usable(int edge, Set<RoadClass> avoid) {
        return from[edge] != to[edge] && !avoid.contains(roadClass[edge]);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(ids.length);
        for (long id : ids) {
            out.writeLong(id);
        }
        out.writeInt(from.length);
        for (int e = 0; e < from.length; e++) {
            out.writeInt(from[e]);
            out.writeInt(to[e]);
            out.writeInt(distance[e]);
            out.writeInt(time[e]);
            out.writeByte(roadClass[e].ordinal());
        }
    }

    static RoadGraph read(DataInputStream in) throws IOException {
        long[] ids = new long[in.readInt()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = in.readLong();
        }
        int m = in.readInt();
        int[] from = new int[m];
        int[] to = new int[m];
        int[] distance = new int[m];
        int[] time = new int[m];
        RoadClass[] roadClass = new RoadClass[m];
        RoadClass[] classes = RoadClass.values();
        for (int e = 0; e < m; e++) {
            from[e] = in.readInt();
            to[e] = in.readInt();
            distance[e] = in.readInt();
            time[e] = in.readInt();
            roadClass[e] = classes[in.readByte()];
        }
        return new RoadGraph(ids, from, to, distance, time, roadClass);
    }
}
