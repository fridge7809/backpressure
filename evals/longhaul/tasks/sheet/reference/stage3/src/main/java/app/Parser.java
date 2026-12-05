package app;

import app.Expr.Binary;
import app.Expr.Call;
import app.Expr.Fn;
import app.Expr.Lit;
import app.Expr.Name;
import app.Expr.Neg;
import app.Expr.Op;
import app.Expr.Range;
import app.Expr.Ref;
import app.Expr.RefError;
import app.Expr.Str;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses formula text (without the leading '=').
 *
 * <pre>
 * comparison := concat (("=" | "<>" | "<" | "<=" | ">" | ">=") concat)*
 * concat     := additive ("&" additive)*
 * additive   := term (("+" | "-") term)*
 * term       := unary (("*" | "/") unary)*
 * unary      := "-" unary | power
 * power      := primary ("^" unary)?
 * primary    := number | string | "#REF!" | "(" comparison ")" | function "(" args ")" | ref (":" ref)? | name
 * </pre>
 */
final class Parser {
    /** The formula text is not valid. */
    static final class ParseException extends Exception {
        ParseException(String message) {
            super(message);
        }
    }

    private interface Level {
        Expr parse() throws ParseException;
    }

    private static final Pattern REF = Pattern.compile("(\\$?)([A-Za-z]+)(\\$?)([0-9]+)");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final String src;
    private int pos;

    private Parser(String src) {
        this.src = src;
    }

    static Expr parse(String formula) throws ParseException {
        Parser p = new Parser(formula);
        Expr e = p.comparison();
        if (p.peek() != 0) throw p.error("unexpected '" + p.src.charAt(p.pos) + "'");
        return e;
    }

    private Expr comparison() throws ParseException {
        return leftAssociative(this::concat, Op.NE, Op.LE, Op.GE, Op.LT, Op.GT, Op.EQ);
    }

    private Expr concat() throws ParseException {
        return leftAssociative(this::additive, Op.CONCAT);
    }

    private Expr additive() throws ParseException {
        return leftAssociative(this::term, Op.ADD, Op.SUB);
    }

    private Expr term() throws ParseException {
        return leftAssociative(this::unary, Op.MUL, Op.DIV);
    }

    private Expr leftAssociative(Level operand, Op... ops) throws ParseException {
        Expr left = operand.parse();
        for (Op op; (op = accept(ops)) != null; ) left = new Binary(op, left, operand.parse());
        return left;
    }

    private Expr unary() throws ParseException {
        return accept(Op.SUB) != null ? new Neg(unary()) : power();
    }

    private Expr power() throws ParseException {
        Expr base = primary();
        return accept(Op.POW) != null ? new Binary(Op.POW, base, unary()) : base;
    }

    private Expr primary() throws ParseException {
        char c = peek();
        if (c == 0) throw error("unexpected end of formula");
        if (c == '(') {
            pos++;
            Expr inner = comparison();
            expect(')');
            return inner;
        }
        if (c == '"') return string();
        if (isDigit(c)) return number();
        if (src.startsWith("#REF!", pos)) {
            pos += 5;
            return RefError.INSTANCE;
        }
        if (isWordChar(c)) return word();
        throw error("unexpected '" + c + "'");
    }

    private Expr word() throws ParseException {
        String word = readWord();
        Matcher ref = REF.matcher(word);
        if (ref.matches()) {
            Expr first = reference(ref);
            if (peek() != ':') return first;
            pos++;
            peek();
            Matcher second = REF.matcher(readWord());
            if (!second.matches()) throw error("cell reference expected after ':'");
            Expr last = reference(second);
            return first instanceof Ref a && last instanceof Ref b ? Range.spanning(a, b) : RefError.INSTANCE;
        }
        if (!IDENTIFIER.matcher(word).matches()) throw error("invalid name '" + word + "'");
        if (peek() == '(') return call(word);
        return new Name(word.toUpperCase(Locale.ROOT));
    }

    private Expr reference(Matcher m) throws ParseException {
        int row = Addr.rowNumber(m.group(4));
        int col = Addr.columnNumber(m.group(2));
        if (row == 0) throw error("row 0 does not exist");
        if (!Addr.inLimits(row, col)) return RefError.INSTANCE;
        return new Ref(row, col, !m.group(3).isEmpty(), !m.group(1).isEmpty());
    }

    private Expr call(String name) throws ParseException {
        Fn fn;
        try {
            fn = Fn.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw error("unknown function " + name);
        }
        expect('(');
        List<Expr> args = new ArrayList<>();
        do {
            args.add(comparison());
        } while (acceptChar(','));
        expect(')');
        if (fn == Fn.IF && args.size() != 3) throw error("IF takes 3 arguments");
        return new Call(fn, List.copyOf(args));
    }

    private Expr string() throws ParseException {
        pos++;
        StringBuilder text = new StringBuilder();
        while (true) {
            if (pos >= src.length()) throw error("unterminated string");
            char c = src.charAt(pos++);
            if (c != '"') {
                text.append(c);
            } else if (pos < src.length() && src.charAt(pos) == '"') {
                text.append('"');
                pos++;
            } else {
                return new Str(text.toString());
            }
        }
    }

    private Expr number() throws ParseException {
        int start = pos;
        skipDigits();
        if (pos < src.length() && src.charAt(pos) == '.') {
            pos++;
            int fraction = pos;
            skipDigits();
            if (pos == fraction) throw error("digit expected after '.'");
        }
        String text = src.substring(start, pos);
        return new Lit(Double.parseDouble(text), new BigDecimal(text).stripTrailingZeros().toPlainString());
    }

    private void skipDigits() {
        while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
    }

    private String readWord() throws ParseException {
        int start = pos;
        while (pos < src.length() && isWordChar(src.charAt(pos))) pos++;
        if (pos == start) throw error("cell reference expected");
        return src.substring(start, pos);
    }

    /** Skips whitespace and returns the next character, or 0 at the end. */
    private char peek() {
        while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
        return pos < src.length() ? src.charAt(pos) : 0;
    }

    private Op accept(Op... ops) {
        peek();
        for (Op op : ops) {
            if (src.startsWith(op.symbol, pos)) {
                pos += op.symbol.length();
                return op;
            }
        }
        return null;
    }

    private boolean acceptChar(char c) {
        if (peek() != c) return false;
        pos++;
        return true;
    }

    private void expect(char c) throws ParseException {
        if (!acceptChar(c)) throw error("'" + c + "' expected");
    }

    private ParseException error(String message) {
        return new ParseException(message + " at position " + (pos + 1));
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isWordChar(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || isDigit(c) || c == '_' || c == '$';
    }
}
