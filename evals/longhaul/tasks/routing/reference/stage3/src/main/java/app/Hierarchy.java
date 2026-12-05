package app;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * A contraction hierarchy. {@code forward} holds each edge u->x with rank(x) > rank(u) under u;
 * {@code backward} holds each edge u->x with rank(u) > rank(x) under x. Both searches therefore
 * only climb. A shortcut records the contracted node it bypasses as its middle (-1 for an original edge).
 */
final class Hierarchy {
    final UpGraph forward;
    final UpGraph backward;

    Hierarchy(UpGraph forward, UpGraph backward) {
        this.forward = forward;
        this.backward = backward;
    }

    int nodeCount() {
        return forward.start.length - 1;
    }

    void write(DataOutputStream out) throws IOException {
        forward.write(out);
        backward.write(out);
    }

    static Hierarchy read(DataInputStream in) throws IOException {
        return new Hierarchy(UpGraph.read(in), UpGraph.read(in));
    }

    record UpGraph(int[] start, int[] head, int[] weight, int[] middle) {
        /** Position of the edge from node to neighbour, or -1. */
        int find(int node, int neighbour) {
            for (int i = start[node]; i < start[node + 1]; i++) {
                if (head[i] == neighbour) {
                    return i;
                }
            }
            return -1;
        }

        void write(DataOutputStream out) throws IOException {
            out.writeInt(start.length);
            for (int s : start) {
                out.writeInt(s);
            }
            out.writeInt(head.length);
            for (int i = 0; i < head.length; i++) {
                out.writeInt(head[i]);
                out.writeInt(weight[i]);
                out.writeInt(middle[i]);
            }
        }

        static UpGraph read(DataInputStream in) throws IOException {
            int[] start = new int[in.readInt()];
            for (int i = 0; i < start.length; i++) {
                start[i] = in.readInt();
            }
            int m = in.readInt();
            int[] head = new int[m];
            int[] weight = new int[m];
            int[] middle = new int[m];
            for (int i = 0; i < m; i++) {
                head[i] = in.readInt();
                weight[i] = in.readInt();
                middle[i] = in.readInt();
            }
            return new UpGraph(start, head, weight, middle);
        }
    }

    /** Collects edges in any order and packs them into an UpGraph. */
    static final class Builder {
        private final int n;
        private int[] owner = new int[16];
        private int[] head = new int[16];
        private int[] weight = new int[16];
        private int[] middle = new int[16];
        private int size;

        Builder(int n) {
            this.n = n;
        }

        void add(int node, int neighbour, int w, int mid) {
            if (size == owner.length) {
                owner = Arrays.copyOf(owner, size * 2);
                head = Arrays.copyOf(head, size * 2);
                weight = Arrays.copyOf(weight, size * 2);
                middle = Arrays.copyOf(middle, size * 2);
            }
            owner[size] = node;
            head[size] = neighbour;
            weight[size] = w;
            middle[size] = mid;
            size++;
        }

        UpGraph build() {
            int[] start = new int[n + 1];
            for (int i = 0; i < size; i++) {
                start[owner[i] + 1]++;
            }
            for (int v = 0; v < n; v++) {
                start[v + 1] += start[v];
            }
            int[] fill = Arrays.copyOf(start, n);
            int[] h = new int[size];
            int[] w = new int[size];
            int[] m = new int[size];
            for (int i = 0; i < size; i++) {
                int slot = fill[owner[i]]++;
                h[slot] = head[i];
                w[slot] = weight[i];
                m[slot] = middle[i];
            }
            return new UpGraph(start, h, w, m);
        }
    }
}
