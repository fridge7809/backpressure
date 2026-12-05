package app;

import java.util.ArrayList;
import java.util.List;

/** A parsed formula. */
sealed interface Expr {
    /** A number literal; {@code text} is its canonical spelling. */
    record Lit(double value, String text) implements Expr {}

    record Str(String text) implements Expr {}

    record Ref(int row, int col, boolean absRow, boolean absCol) implements Expr {
        Addr addr() {
            return new Addr(row, col);
        }

        Ref withRow(int newRow) {
            return new Ref(newRow, col, absRow, absCol);
        }

        Ref withCol(int newCol) {
            return new Ref(row, newCol, absRow, absCol);
        }
    }

    /** A rectangle of cells; {@code first} is its top-left corner and {@code last} its bottom-right one. */
    record Range(Ref first, Ref last) implements Expr {
        /** The rectangle spanned by two corners given in any order; '$' flags stay with their coordinate. */
        static Range spanning(Ref a, Ref b) {
            Ref top = a.row() <= b.row() ? a : b;
            Ref bottom = top == a ? b : a;
            Ref left = a.col() <= b.col() ? a : b;
            Ref right = left == a ? b : a;
            return new Range(
                    new Ref(top.row(), left.col(), top.absRow(), left.absCol()),
                    new Ref(bottom.row(), right.col(), bottom.absRow(), right.absCol()));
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

    /** A named range; {@code name} is upper case. */
    record Name(String name) implements Expr {}

    /** A reference to a cell that no longer exists or lies outside the sheet. */
    enum RefError implements Expr { INSTANCE }

    record Neg(Expr operand) implements Expr {}

    record Binary(Op op, Expr left, Expr right) implements Expr {}

    record Call(Fn fn, List<Expr> args) implements Expr {}

    enum Op {
        EQ("=", 1), NE("<>", 1), LT("<", 1), LE("<=", 1), GT(">", 1), GE(">=", 1),
        CONCAT("&", 2),
        ADD("+", 3), SUB("-", 3),
        MUL("*", 4), DIV("/", 4),
        POW("^", 6);

        final String symbol;
        final int precedence;

        Op(String symbol, int precedence) {
            this.symbol = symbol;
            this.precedence = precedence;
        }
    }

    enum Fn { SUM, MIN, MAX, AVG, COUNT, IF }
}
