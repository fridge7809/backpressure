package app;

import app.Expr.Name;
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

/**
 * A grid of cells with up-to-date values. A content change recomputes only the formulas that depend on it;
 * row and column insertions and deletions rewrite every formula and recompute the whole sheet.
 */
final class Sheet implements Evaluator.Env {
    private final Map<Addr, Cell> cells = new HashMap<>();
    private final Map<Addr, Value> values = new HashMap<>();
    /** For each formula cell, the cells it reads. */
    private final Map<Addr, Set<Addr>> precedents = new HashMap<>();
    /** For each cell, the formula cells that read it. */
    private final Map<Addr, Set<Addr>> dependents = new HashMap<>();
    /** Upper-case name to its {@link Range} (or #REF! once deleted). */
    private final Map<String, Expr> names = new HashMap<>();
    private final Evaluator evaluator = new Evaluator(this);
    private int rows;
    private int cols;

    static Sheet fromCsv(List<List<String>> grid) {
        Sheet sheet = new Sheet();
        sheet.rows = grid.size();
        for (int r = 0; r < grid.size(); r++) {
            List<String> line = grid.get(r);
            sheet.cols = Math.max(sheet.cols, line.size());
            for (int c = 0; c < line.size(); c++) {
                Cell cell = Cell.parse(line.get(c));
                if (cell != null) sheet.cells.put(new Addr(r + 1, c + 1), cell);
            }
        }
        sheet.rebuild();
        return sheet;
    }

    @Override
    public Value valueAt(Addr addr) {
        return values.getOrDefault(addr, Value.BLANK);
    }

    @Override
    public Expr name(String name) {
        return names.get(name);
    }

    void set(Addr addr, String content) {
        grow(addr);
        place(addr, Cell.parse(content));
        recalc(List.of(addr));
    }

    void fill(Addr source, Range target) {
        Cell original = cells.get(source);
        List<Addr> targets = target.cells();
        for (Addr to : targets) {
            grow(to);
            place(to, original == null || !original.isFormula()
                    ? original
                    : Cell.ofFormula(Rewrite.shift(original.formula(), to.row() - source.row(), to.col() - source.col())));
        }
        recalc(targets);
    }

    void defineName(String name, Range target) {
        names.put(name, target);
        List<Addr> users = new ArrayList<>();
        cells.forEach((addr, cell) -> {
            if (cell.isFormula() && Rewrite.mentions(cell.formula(), name)) users.add(addr);
        });
        users.forEach(addr -> place(addr, cells.get(addr)));
        recalc(users);
    }

    void insertRow(int at) {
        restructure(true, AxisEdit.insert(at, Addr.MAX_ROW));
        if (at <= rows) rows++;
    }

    void deleteRow(int at) {
        restructure(true, AxisEdit.delete(at));
        if (at <= rows) rows--;
    }

    void insertCol(int at) {
        restructure(false, AxisEdit.insert(at, Addr.MAX_COL));
        if (at <= cols) cols++;
    }

    void deleteCol(int at) {
        restructure(false, AxisEdit.delete(at));
        if (at <= cols) cols--;
    }

    /** The value of one cell as a CSV field. */
    String display(Addr addr) {
        return Csv.field(valueAt(addr).display());
    }

    /** The grid as CSV: values, or formula text instead of the values of formula cells. */
    String render(boolean showFormulas) {
        StringBuilder out = new StringBuilder();
        for (int r = 1; r <= rows; r++) {
            for (int c = 1; c <= cols; c++) {
                if (c > 1) out.append(',');
                Addr addr = new Addr(r, c);
                Cell cell = cells.get(addr);
                boolean formulaText = showFormulas && cell != null && cell.source().startsWith("=");
                out.append(Csv.field(formulaText ? cell.source() : valueAt(addr).display()));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private void grow(Addr addr) {
        rows = Math.max(rows, addr.row());
        cols = Math.max(cols, addr.col());
    }

    private void restructure(boolean alongRows, AxisEdit edit) {
        Map<Addr, Cell> moved = new HashMap<>();
        cells.forEach((addr, cell) -> {
            int pos = alongRows ? addr.row() : addr.col();
            int[] span = edit.apply(pos, pos);
            if (span == null) return;
            Addr to = alongRows ? new Addr(span[0], addr.col()) : new Addr(addr.row(), span[0]);
            moved.put(to, cell.isFormula() ? Cell.ofFormula(Rewrite.structural(cell.formula(), alongRows, edit)) : cell);
        });
        names.replaceAll((name, target) -> Rewrite.structural(target, alongRows, edit));
        cells.clear();
        cells.putAll(moved);
        rebuild();
    }

    private void rebuild() {
        Map<Addr, Cell> all = new HashMap<>(cells);
        cells.clear();
        values.clear();
        precedents.clear();
        dependents.clear();
        all.forEach(this::place);
        recalc(new ArrayList<>(precedents.keySet()));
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
        Rewrite.leaves(cell.formula(), leaf -> addCells(reads, leaf instanceof Name n ? names.get(n.name()) : leaf));
        precedents.put(addr, reads);
        for (Addr p : reads) dependents.computeIfAbsent(p, k -> new HashSet<>()).add(addr);
    }

    private static void addCells(Set<Addr> into, Expr area) {
        if (area instanceof Ref r) into.add(r.addr());
        else if (area instanceof Range g) into.addAll(g.cells());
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
