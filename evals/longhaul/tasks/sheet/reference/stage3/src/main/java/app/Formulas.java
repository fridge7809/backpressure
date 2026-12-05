package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Lit;
import app.Expr.Name;
import app.Expr.Neg;
import app.Expr.Op;
import app.Expr.Range;
import app.Expr.Ref;
import app.Expr.RefError;
import app.Expr.Str;

/** Prints formulas in canonical form: no spaces, upper case, and only the parentheses the meaning needs. */
final class Formulas {
    private static final int UNARY = 5;
    private static final int PRIMARY = 7;

    private Formulas() {}

    static String print(Expr e) {
        StringBuilder sb = new StringBuilder();
        write(sb, e);
        return sb.toString();
    }

    private static int level(Expr e) {
        return switch (e) {
            case Binary b -> b.op().precedence;
            case Neg n -> UNARY;
            default -> PRIMARY;
        };
    }

    private static void write(StringBuilder sb, Expr e) {
        switch (e) {
            case Lit l -> sb.append(l.text());
            case Str s -> sb.append('"').append(s.text().replace("\"", "\"\"")).append('"');
            case Ref r -> ref(sb, r);
            case Range r -> {
                ref(sb, r.first());
                sb.append(':');
                ref(sb, r.last());
            }
            case Name n -> sb.append(n.name());
            case RefError x -> sb.append("#REF!");
            case Neg n -> {
                sb.append('-');
                operand(sb, n.operand(), level(n.operand()) < UNARY);
            }
            case Binary b -> {
                int p = b.op().precedence;
                boolean power = b.op() == Op.POW;
                operand(sb, b.left(), level(b.left()) < (power ? PRIMARY : p));
                sb.append(b.op().symbol);
                operand(sb, b.right(), power ? level(b.right()) < UNARY : level(b.right()) <= p);
            }
            case Call c -> {
                sb.append(c.fn().name()).append('(');
                for (int i = 0; i < c.args().size(); i++) {
                    if (i > 0) sb.append(',');
                    write(sb, c.args().get(i));
                }
                sb.append(')');
            }
        }
    }

    private static void operand(StringBuilder sb, Expr e, boolean parenthesize) {
        if (parenthesize) sb.append('(');
        write(sb, e);
        if (parenthesize) sb.append(')');
    }

    private static void ref(StringBuilder sb, Ref r) {
        if (r.absCol()) sb.append('$');
        sb.append(Addr.columnName(r.col()));
        if (r.absRow()) sb.append('$');
        sb.append(r.row());
    }
}
