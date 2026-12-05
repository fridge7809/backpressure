package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Name;
import app.Expr.Neg;
import app.Expr.Range;
import app.Expr.Ref;
import app.Expr.RefError;
import java.util.function.Consumer;
import java.util.function.Function;

/** Walks and rewrites the references in formulas. */
final class Rewrite {
    private Rewrite() {}

    /** Passes every reference, range and name in the formula to {@code out}. */
    static void leaves(Expr e, Consumer<Expr> out) {
        switch (e) {
            case Neg n -> leaves(n.operand(), out);
            case Binary b -> {
                leaves(b.left(), out);
                leaves(b.right(), out);
            }
            case Call c -> c.args().forEach(arg -> leaves(arg, out));
            default -> out.accept(e);
        }
    }

    static boolean mentions(Expr e, String name) {
        boolean[] found = {false};
        leaves(e, leaf -> found[0] |= leaf instanceof Name n && n.name().equals(name));
        return found[0];
    }

    /** Rewrites the formula for a row (alongRows) or column insertion or deletion. */
    static Expr structural(Expr e, boolean alongRows, AxisEdit edit) {
        return mapRefs(e,
                r -> {
                    int pos = coordinate(r, alongRows);
                    int[] span = edit.apply(pos, pos);
                    return span == null ? RefError.INSTANCE : moved(r, alongRows, span[0]);
                },
                g -> {
                    int[] span = edit.apply(coordinate(g.first(), alongRows), coordinate(g.last(), alongRows));
                    if (span == null) return RefError.INSTANCE;
                    return new Range(moved(g.first(), alongRows, span[0]), moved(g.last(), alongRows, span[1]));
                });
    }

    /** Rewrites the formula for a copy that lies dRows below and dCols right of the original; '$' parts stay. */
    static Expr shift(Expr e, int dRows, int dCols) {
        return mapRefs(e,
                r -> {
                    Ref s = shifted(r, dRows, dCols);
                    return s == null ? RefError.INSTANCE : s;
                },
                g -> {
                    Ref a = shifted(g.first(), dRows, dCols);
                    Ref b = shifted(g.last(), dRows, dCols);
                    return a == null || b == null ? RefError.INSTANCE : Range.spanning(a, b);
                });
    }

    private static Ref shifted(Ref r, int dRows, int dCols) {
        int row = r.absRow() ? r.row() : r.row() + dRows;
        int col = r.absCol() ? r.col() : r.col() + dCols;
        return Addr.inLimits(row, col) ? new Ref(row, col, r.absRow(), r.absCol()) : null;
    }

    private static int coordinate(Ref r, boolean alongRows) {
        return alongRows ? r.row() : r.col();
    }

    private static Ref moved(Ref r, boolean alongRows, int to) {
        return alongRows ? r.withRow(to) : r.withCol(to);
    }

    private static Expr mapRefs(Expr e, Function<Ref, Expr> onRef, Function<Range, Expr> onRange) {
        return switch (e) {
            case Ref r -> onRef.apply(r);
            case Range r -> onRange.apply(r);
            case Neg n -> new Neg(mapRefs(n.operand(), onRef, onRange));
            case Binary b -> new Binary(b.op(), mapRefs(b.left(), onRef, onRange), mapRefs(b.right(), onRef, onRange));
            case Call c -> new Call(c.fn(), c.args().stream().map(arg -> mapRefs(arg, onRef, onRange)).toList());
            default -> e;
        };
    }
}
