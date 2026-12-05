package backpressure.baseline;

import backpressure.parse.MethodUnit;
import com.sun.source.tree.MethodTree;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pairs current methods with their base versions (FR-2). Identity is class path plus name ({@link MethodUnit#name}).
 * Among overloads, an identical parameter type list wins; otherwise the base overload sharing the most parameter types,
 * then the closest parameter count, then the earliest one. Each base method pairs at most once. Unpaired methods,
 * renamed ones included, are new.
 */
public final class MethodMatcher {
    private MethodMatcher() {}

    /** @return current method to its base version; current methods absent from the map are new */
    public static Map<MethodUnit, MethodUnit> match(List<MethodUnit> current, List<MethodUnit> base) {
        var byName = new HashMap<String, List<MethodUnit>>();
        for (var b : base) byName.computeIfAbsent(b.name(), k -> new ArrayList<>()).add(b);
        var pairs = new IdentityHashMap<MethodUnit, MethodUnit>();
        var used = new HashSet<MethodUnit>();
        for (var c : current) { // exact signatures first, so a changed overload cannot steal an unchanged one's base
            for (var b : byName.getOrDefault(c.name(), List.of())) {
                if (!used.contains(b) && types(b).equals(types(c))) {
                    pairs.put(c, b);
                    used.add(b);
                    break;
                }
            }
        }
        for (var c : current) {
            if (pairs.containsKey(c)) continue;
            var tc = types(c);
            byName.getOrDefault(c.name(), List.of()).stream()
                    .filter(b -> !used.contains(b))
                    .min(Comparator.<MethodUnit>comparingInt(b -> -shared(types(b), tc))
                            .thenComparingInt(b -> Math.abs(types(b).size() - tc.size())))
                    .ifPresent(b -> {
                        pairs.put(c, b);
                        used.add(b);
                    });
        }
        return pairs;
    }

    private static List<String> types(MethodUnit m) {
        return m.declaration() instanceof MethodTree t
                ? t.getParameters().stream().map(p -> String.valueOf(p.getType())).toList()
                : List.of();
    }

    private static int shared(List<String> a, List<String> b) {
        var rest = new ArrayList<>(b);
        int n = 0;
        for (var t : a) if (rest.remove(t)) n++;
        return n;
    }
}
