package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Neg;
import app.Expr.Range;
import app.Expr.Ref;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A grid of cells and their values. */
final class Sheet implements Evaluator.Env {
    private final Map<Addr, Cell> cells = new HashMap<>();
    private final Map<Addr, Value> values = new HashMap<>();
    /** For each formula cell, the cells it reads. */
    private final Map<Addr, Set<Addr>> precedents = new HashMap<>();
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
        sheet.evaluate();
        return sheet;
    }

    @Override
    public Value valueAt(Addr addr) {
        return values.getOrDefault(addr, Value.BLANK);
    }

    String render() {
        StringBuilder out = new StringBuilder();
        for (int r = 1; r <= rows; r++) {
            for (int c = 1; c <= cols; c++) {
                if (c > 1) out.append(',');
                out.append(Csv.field(valueAt(new Addr(r, c)).display()));
            }
            out.append('\n');
        }
        return out.toString();
    }

    /** Stores a cell's content and the cells it reads; does not evaluate. */
    private void place(Addr addr, Cell cell) {
        if (cell == null) return;
        cells.put(addr, cell);
        if (!cell.isFormula()) {
            values.put(addr, cell.constant());
            return;
        }
        Set<Addr> reads = new HashSet<>();
        collectReads(cell.formula(), reads);
        precedents.put(addr, reads);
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

    /** Evaluates every formula, each after the cells it reads; cells on a cycle get #CYCLE!. */
    private void evaluate() {
        for (List<Addr> component : Graph.components(precedents.keySet(), precedents::get)) {
            Addr first = component.get(0);
            if (component.size() > 1 || precedents.get(first).contains(first)) {
                component.forEach(addr -> values.put(addr, Value.Err.CYCLE));
            } else {
                Value v = evaluator.eval(cells.get(first).formula());
                values.put(first, v == Value.BLANK ? new Value.Num(0) : v);
            }
        }
    }
}
