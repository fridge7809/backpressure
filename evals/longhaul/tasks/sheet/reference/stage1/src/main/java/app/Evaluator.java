package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Lit;
import app.Expr.Neg;
import app.Expr.Range;
import app.Expr.Ref;
import app.Expr.RefError;
import app.Value.Err;
import app.Value.Num;
import java.util.List;

/** Computes the value of a formula from the current values of the cells it reads. */
final class Evaluator {
    /** Where a formula reads cell values from. */
    interface Env {
        Value valueAt(Addr addr);
    }

    private final Env env;

    Evaluator(Env env) {
        this.env = env;
    }

    Value eval(Expr e) {
        return switch (e) {
            case Lit l -> number(l.value());
            case Ref r -> env.valueAt(r.addr());
            case Range r -> r.isSingleCell() ? env.valueAt(r.first().addr()) : Err.VALUE;
            case RefError x -> Err.REF;
            case Neg n -> negate(toNumber(eval(n.operand())));
            case Binary b -> arithmetic(b);
            case Call c -> aggregate(c.fn(), c.args());
        };
    }

    private Value arithmetic(Binary b) {
        Value l = toNumber(eval(b.left()));
        if (!(l instanceof Num left)) return l;
        Value r = toNumber(eval(b.right()));
        if (!(r instanceof Num right)) return r;
        double x = left.value();
        double y = right.value();
        return switch (b.op()) {
            case ADD -> number(x + y);
            case SUB -> number(x - y);
            case MUL -> number(x * y);
            case DIV -> y == 0 ? Err.DIV0 : number(x / y);
            case POW -> x == 0 && y < 0 ? Err.DIV0 : number(Math.pow(x, y));
        };
    }

    private Value aggregate(Expr.Fn fn, List<Expr> args) {
        Stats stats = new Stats();
        for (Expr arg : args) {
            if (arg instanceof Ref || arg instanceof Range) {
                List<Addr> cells = arg instanceof Ref r ? List.of(r.addr()) : ((Range) arg).cells();
                for (Addr a : cells) {
                    Value v = env.valueAt(a);
                    if (v instanceof Err) return v;
                    if (v instanceof Num x) stats.add(x.value());
                }
            } else {
                Value v = toNumber(eval(arg));
                if (!(v instanceof Num x)) return v;
                stats.add(x.value());
            }
        }
        return switch (fn) {
            case SUM -> number(stats.sum);
            case MIN -> new Num(stats.count == 0 ? 0 : stats.min);
            case MAX -> new Num(stats.count == 0 ? 0 : stats.max);
            case AVG -> stats.count == 0 ? Err.DIV0 : number(stats.sum / stats.count);
            case COUNT -> new Num(stats.count);
        };
    }

    private static final class Stats {
        double sum;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        int count;

        void add(double x) {
            sum += x;
            min = Math.min(min, x);
            max = Math.max(max, x);
            count++;
        }
    }

    /** A number, an empty cell (as 0), or the error that prevents using the value as a number. */
    private static Value toNumber(Value v) {
        return switch (v) {
            case Num n -> n;
            case Value.Blank b -> new Num(0);
            case Value.Text t -> Err.VALUE;
            case Err e -> e;
        };
    }

    private static Value negate(Value v) {
        return v instanceof Num x ? new Num(-x.value()) : v;
    }

    private static Value number(double x) {
        return Double.isFinite(x) ? new Num(x) : Err.VALUE;
    }
}
