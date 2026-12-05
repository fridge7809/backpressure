package app;

/** Compressed forward adjacency: the edges of node v are head/weight[start[v] .. start[v+1]). */
record Adjacency(int[] start, int[] head, int[] weight) {
    int nodeCount() {
        return start.length - 1;
    }
}
