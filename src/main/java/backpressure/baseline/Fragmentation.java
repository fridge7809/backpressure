package backpressure.baseline;

import backpressure.metrics.Metric;
import backpressure.metrics.MethodMetrics;
import backpressure.parse.MethodUnit;
import backpressure.report.Finding;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.Modifier;

/**
 * The fragmentation counter-signal for one file (FR-5, docs/metrics.md#fragmentation). A <em>fragment</em> is a
 * private method with no base version, cognitive complexity at most k, and exactly one call site in the file, outside
 * itself. Calls are matched by simple name and argument count; a method reference to the name disqualifies it. A
 * chain of fragments belongs to the first method up the chain that is not a fragment (the root). A root with at least
 * N fragments is flagged.
 */
public final class Fragmentation {
    private Fragmentation() {}

    /**
     * @param current every method of the current file, in source order
     * @param base every method of the base version; empty when the file is new or its base is unparseable
     */
    public static List<Finding.Fragmentation> flags(String path, List<MethodUnit> current, List<MethodUnit> base,
            int helpers, int maxCognitive) {
        var callSites = new HashMap<String, List<MethodUnit>>();
        var referenced = new HashSet<String>();
        for (var m : current) scanCalls(m, callSites, referenced);
        var declared = new HashMap<String, Integer>();
        for (var m : current) if (m.simpleName() != null) declared.merge(key(m), 1, Integer::sum);
        var paired = MethodMatcher.match(current, base);

        var callerOf = new IdentityHashMap<MethodUnit, MethodUnit>();
        for (var m : current) {
            if (!(m.declaration() instanceof MethodTree t) || !t.getModifiers().getFlags().contains(Modifier.PRIVATE)) continue;
            if (paired.containsKey(m) || referenced.contains(m.simpleName()) || declared.get(key(m)) != 1) continue;
            var sites = callSites.getOrDefault(key(m), List.of());
            if (sites.size() != 1 || sites.get(0) == m) continue;
            if (MethodMetrics.compute(m).get(Metric.COGNITIVE) > maxCognitive) continue;
            callerOf.put(m, sites.get(0));
        }

        var count = new LinkedHashMap<MethodUnit, Integer>();
        for (var m : current) {
            if (!callerOf.containsKey(m)) continue;
            var root = root(m, callerOf);
            if (root != null) count.merge(root, 1, Integer::sum);
        }
        var rule = ">=" + helpers + " helpers,cc<=" + maxCognitive;
        var out = new ArrayList<Finding.Fragmentation>();
        count.forEach((root, n) -> {
            if (n >= helpers) out.add(new Finding.Fragmentation(path, root.name(), root.line(), n, rule));
        });
        return out;
    }

    /** The first non-fragment up the call chain; null for a cycle of fragments. */
    private static MethodUnit root(MethodUnit fragment, Map<MethodUnit, MethodUnit> callerOf) {
        var seen = java.util.Collections.newSetFromMap(new IdentityHashMap<MethodUnit, Boolean>());
        var m = fragment;
        while (callerOf.containsKey(m)) {
            if (!seen.add(m)) return null;
            m = callerOf.get(m);
        }
        return m;
    }

    private static String key(MethodUnit m) {
        return m.simpleName() + "/" + m.parameterCount();
    }

    /** Records each unqualified or {@code this.}-qualified call in {@code unit}, lambdas and local classes included. */
    private static void scanCalls(MethodUnit unit, Map<String, List<MethodUnit>> callSites, Set<String> referenced) {
        unit.declaration().accept(new TreeScanner<Void, Void>() {
            @Override
            public Void visitMethodInvocation(MethodInvocationTree node, Void p) {
                String name = switch (node.getMethodSelect()) {
                    case IdentifierTree id -> id.getName().toString();
                    case MemberSelectTree s when s.getExpression() instanceof IdentifierTree q
                            && q.getName().contentEquals("this") -> s.getIdentifier().toString();
                    default -> null;
                };
                if (name != null) callSites.computeIfAbsent(name + "/" + node.getArguments().size(), k -> new ArrayList<>()).add(unit);
                return super.visitMethodInvocation(node, p);
            }

            @Override
            public Void visitMemberReference(MemberReferenceTree node, Void p) {
                referenced.add(node.getName().toString());
                return super.visitMemberReference(node, p);
            }
        }, null);
    }
}
