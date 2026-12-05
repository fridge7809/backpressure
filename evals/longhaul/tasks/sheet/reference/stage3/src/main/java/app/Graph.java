package app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Strongly connected components (Tarjan's algorithm, iterative so that long chains cannot overflow the stack). */
final class Graph<T> {
    private record Frame<T>(T node, Iterator<T> edges) {}

    private final Set<T> nodes;
    private final Function<T, ? extends Collection<T>> edges;
    private final Map<T, Integer> index = new HashMap<>();
    private final Map<T, Integer> low = new HashMap<>();
    private final Deque<T> stack = new ArrayDeque<>();
    private final Set<T> onStack = new HashSet<>();
    private final List<List<T>> components = new ArrayList<>();

    private Graph(Set<T> nodes, Function<T, ? extends Collection<T>> edges) {
        this.nodes = nodes;
        this.edges = edges;
    }

    /**
     * The components of the subgraph induced by {@code nodes}, each listed after every component it has an edge to.
     */
    static <T> List<List<T>> components(Set<T> nodes, Function<T, ? extends Collection<T>> edges) {
        Graph<T> graph = new Graph<>(nodes, edges);
        for (T node : nodes) {
            if (!graph.index.containsKey(node)) graph.connect(node);
        }
        return graph.components;
    }

    private void connect(T root) {
        Deque<Frame<T>> calls = new ArrayDeque<>();
        calls.push(enter(root));
        while (!calls.isEmpty()) {
            Frame<T> frame = calls.peek();
            if (frame.edges().hasNext()) {
                T next = frame.edges().next();
                if (!nodes.contains(next)) continue;
                if (!index.containsKey(next)) calls.push(enter(next));
                else if (onStack.contains(next)) lower(frame.node(), index.get(next));
            } else {
                calls.pop();
                if (!calls.isEmpty()) lower(calls.peek().node(), low.get(frame.node()));
                if (low.get(frame.node()).equals(index.get(frame.node()))) emit(frame.node());
            }
        }
    }

    private Frame<T> enter(T node) {
        int i = index.size();
        index.put(node, i);
        low.put(node, i);
        stack.push(node);
        onStack.add(node);
        return new Frame<>(node, edges.apply(node).iterator());
    }

    private void lower(T node, int to) {
        if (to < low.get(node)) low.put(node, to);
    }

    private void emit(T root) {
        List<T> component = new ArrayList<>();
        T node;
        do {
            node = stack.pop();
            onStack.remove(node);
            component.add(node);
        } while (!node.equals(root));
        components.add(component);
    }
}
