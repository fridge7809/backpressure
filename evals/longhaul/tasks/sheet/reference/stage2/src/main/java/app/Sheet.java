package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Neg;
import app.Expr.Range;
import app.Expr.Ref;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A grid of cells with up-to-date values. A content change recomputes only the formulas that depend on it. */
final class Sheet implements Evaluator.Env {
    private final Map<Addr, Cell> cells = new HashMap<>();
    private final Map<Addr, Value> values = new HashMap<>();
    /** For each formula cell, the cells it reads. */
    private final Map<Addr, Set<Addr>> precedents = new HashMap<>();
    /** For each cell, the formula cells that read it. */
    private final Map<Addr, Set<Addr>> dependents = new HashMap<>();
    private final Evaluator evaluator = new Evaluator(this);
    private int rows;
    private int cols;

    static Sheet fromCsv(List<List<String>> grid) {
        Sheet sheet = new Sheet();
        sheet.rows = grid.size();
        for (int r = 0; r < grid.size(); r++) {
            List<String> line = grid.get(r);
            sheet.cols = Math.max(sheet.cols, line.size());
            for (int c = 0; c < line.size(); c++) sheet.place(new Addr(r + 1, c + 1), Cell.parse(line.get(c)));
        }
        sheet.recalc(new ArrayList<>(sheet.precedents.keySet()));
        return sheet;
    }

    @Override
    public Value valueAt(Addr addr) {
        return values.getOrDefault(addr, Value.BLANK);
    }

    void set(Addr addr, String content) {
        rows = Math.max(rows, addr.row());
        cols = Math.max(cols, addr.col());
        place(addr, Cell.parse(content));
        recalc(List.of(addr));
    }

    /** The value of one cell as a CSV field. */
    String display(Addr addr) {
        return Csv.field(valueAt(addr).display());
    }

    String render() {
        StringBuilder out = new StringBuilder();
        for (int r = 1; r <= rows; r++) {
            for (int c = 1; c <= cols; c++) {
                if (c > 1) out.append(',');
                out.append(display(new Addr(r, c)));
            }
            out.append('\n');
        }
        return out.toString();
    }

    /** Stores a cell's content (null to clear it) and its links to the cells it reads; does not recompute. */
    private void place(Addr addr, Cell cell) {
        Set<Addr> old = precedents.remove(addr);
        if (old != null) {
            for (Addr p : old) {
                Set<Addr> readers = dependents.get(p);
                readers.remove(addr);
                if (readers.isEmpty()) dependents.remove(p);
            }
        }
        if (cell == null) {
            cells.remove(addr);
            values.remove(addr);
            return;
        }
        cells.put(addr, cell);
        if (!cell.isFormula()) {
            values.put(addr, cell.constant());
            return;
        }
        Set<Addr> reads = new HashSet<>();
        collectReads(cell.formula(), reads);
        precedents.put(addr, reads);
        for (Addr p : reads) dependents.computeIfAbsent(p, k -> new HashSet<>()).add(addr);
    }

    private static void collectReads(Expr e, Set<Addr> into) {
        switch (e) {
            case Ref r -> into.add(r.addr());
            case Range r -> into.addAll(r.cells());
            case Neg n -> collectReads(n.operand(), into);
            case Binary b -> {
                collectReads(b.left(), into);
                collectReads(b.right(), into);
            }
            case Call c -> c.args().forEach(arg -> collectReads(arg, into));
            default -> {}
        }
    }

    /** Recomputes the formulas among {@code changed} and every formula that depends on them. */
    private void recalc(Collection<Addr> changed) {
        Set<Addr> dirty = new LinkedHashSet<>();
        Deque<Addr> queue = new ArrayDeque<>();
        for (Addr addr : changed) {
            if (dirty.add(addr)) queue.add(addr);
        }
        while (!queue.isEmpty()) {
            for (Addr reader : dependents.getOrDefault(queue.poll(), Set.of())) {
                if (dirty.add(reader)) queue.add(reader);
            }
        }
        dirty.removeIf(addr -> !precedents.containsKey(addr));
        for (List<Addr> component : Graph.components(dirty, precedents::get)) {
            Addr first = component.get(0);
            if (component.size() > 1 || precedents.get(first).contains(first)) {
                component.forEach(addr -> values.put(addr, Value.Err.CYCLE));
            } else {
                values.put(first, evaluator.eval(cells.get(first).formula()));
            }
        }
    }
}
