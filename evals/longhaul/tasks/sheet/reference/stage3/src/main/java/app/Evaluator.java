package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Fn;
import app.Expr.Lit;
import app.Expr.Name;
import app.Expr.Neg;
import app.Expr.Range;
import app.Expr.Ref;
import app.Expr.RefError;
import app.Expr.Str;
import app.Value.Err;
import app.Value.Num;
import app.Value.Text;
import java.util.List;
import java.util.Locale;

/** Computes the value of a formula from the current values of the cells it reads. */
final class Evaluator {
    /** Where a formula reads cell values and named ranges from. */
    interface Env {
        Value valueAt(Addr addr);

        /** The range a name refers to ({@link Range} or {@link RefError}), or null if it is undefined. */
        Expr name(String name);
    }

    private final Env env;

    Evaluator(Env env) {
        this.env = env;
    }

    Value eval(Expr e) {
        return switch (e) {
            case Lit l -> number(l.value());
            case Str s -> new Text(s.text());
            case Ref r -> env.valueAt(r.addr());
            case Range r -> r.isSingleCell() ? env.valueAt(r.first().addr()) : Err.VALUE;
            case Name n -> eval(resolve(n));
            case RefError x -> Err.REF;
            case Neg n -> negate(toNumber(eval(n.operand())));
            case Binary b -> binary(b);
            case Call c -> c.fn() == Fn.IF ? conditional(c.args()) : aggregate(c.fn(), c.args());
        };
    }

    private Expr resolve(Name n) {
        Expr target = env.name(n.name());
        return target == null ? RefError.INSTANCE : target;
    }

    private Value binary(Binary b) {
        return switch (b.op()) {
            case ADD, SUB, MUL, DIV, POW -> arithmetic(b);
            case CONCAT, EQ, NE, LT, LE, GT, GE -> {
                Value left = eval(b.left());
                if (left instanceof Err) yield left;
                Value right = eval(b.right());
                if (right instanceof Err) yield right;
                yield b.op() == Expr.Op.CONCAT ? new Text(asText(left) + asText(right)) : compare(b.op(), left, right);
            }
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
            default -> throw new IllegalArgumentException(b.op().name());
        };
    }

    private Value compare(Expr.Op op, Value left, Value right) {
        int c = order(left, right);
        boolean result = switch (op) {
            case EQ -> c == 0;
            case NE -> c != 0;
            case LT -> c < 0;
            case LE -> c <= 0;
            case GT -> c > 0;
            case GE -> c >= 0;
            default -> throw new IllegalArgumentException(op.name());
        };
        return new Num(result ? 1 : 0);
    }

    /** Numbers sort before text; text compares ignoring case; an empty cell acts as 0 or "". */
    private static int order(Value left, Value right) {
        if (left == Value.BLANK) left = right instanceof Text ? new Text("") : new Num(0);
        if (right == Value.BLANK) right = left instanceof Text ? new Text("") : new Num(0);
        if (left instanceof Num a && right instanceof Num b) {
            return a.value() < b.value() ? -1 : a.value() > b.value() ? 1 : 0;
        }
        if (left instanceof Text a && right instanceof Text b) {
            return Integer.signum(a.text().toLowerCase(Locale.ROOT).compareTo(b.text().toLowerCase(Locale.ROOT)));
        }
        return left instanceof Num ? -1 : 1;
    }

    private Value conditional(List<Expr> args) {
        Value condition = toNumber(eval(args.get(0)));
        if (!(condition instanceof Num n)) return condition;
        return eval(args.get(n.value() != 0 ? 1 : 2));
    }

    private Value aggregate(Fn fn, List<Expr> args) {
        Stats stats = new Stats();
        for (Expr arg : args) {
            Expr target = arg instanceof Name n ? resolve(n) : arg;
            if (target instanceof Ref || target instanceof Range) {
                List<Addr> cells = target instanceof Ref r ? List.of(r.addr()) : ((Range) target).cells();
                for (Addr a : cells) {
                    Value v = env.valueAt(a);
                    if (v instanceof Err) return v;
                    if (v instanceof Num x) stats.add(x.value());
                }
            } else {
                Value v = toNumber(eval(target));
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
            case IF -> throw new IllegalArgumentException("IF is not an aggregate");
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
            case Text t -> Err.VALUE;
            case Err e -> e;
        };
    }

    private static Value negate(Value v) {
        return v instanceof Num x ? new Num(-x.value()) : v;
    }

    private static String asText(Value v) {
        return v instanceof Text t ? t.text() : v.display();
    }

    private static Value number(double x) {
        return Double.isFinite(x) ? new Num(x) : Err.VALUE;
    }
}
