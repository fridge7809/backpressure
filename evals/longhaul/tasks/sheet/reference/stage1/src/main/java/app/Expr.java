package app;

import java.util.ArrayList;
import java.util.List;

/** A parsed formula. */
sealed interface Expr {
    record Lit(double value) implements Expr {}

    record Ref(int row, int col) implements Expr {
        Addr addr() {
            return new Addr(row, col);
        }

    }

    /** A rectangle of cells; {@code first} is its top-left corner and {@code last} its bottom-right one. */
    record Range(Ref first, Ref last) implements Expr {
        /** The rectangle spanned by two corners given in any order. */
        static Range spanning(Ref a, Ref b) {
            return new Range(
                    new Ref(Math.min(a.row(), b.row()), Math.min(a.col(), b.col())),
                    new Ref(Math.max(a.row(), b.row()), Math.max(a.col(), b.col())));
        }

        boolean isSingleCell() {
            return first.row() == last.row() && first.col() == last.col();
        }

        /** The cells in row-major order. */
        List<Addr> cells() {
            List<Addr> cells = new ArrayList<>();
            for (int r = first.row(); r <= last.row(); r++) {
                for (int c = first.col(); c <= last.col(); c++) cells.add(new Addr(r, c));
            }
            return cells;
        }
    }

    /** A reference to a cell outside the sheet. */
    enum RefError implements Expr { INSTANCE }

    record Neg(Expr operand) implements Expr {}

    record Binary(Op op, Expr left, Expr right) implements Expr {}

    record Call(Fn fn, List<Expr> args) implements Expr {}

    enum Op {
        ADD("+"), SUB("-"), MUL("*"), DIV("/"), POW("^");

        final String symbol;

        Op(String symbol) {
            this.symbol = symbol;
        }
    }

    enum Fn { SUM, MIN, MAX, AVG, COUNT }
}
