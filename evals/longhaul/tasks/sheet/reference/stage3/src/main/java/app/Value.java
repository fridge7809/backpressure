package app;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** The value of a cell. */
sealed interface Value {
    Value BLANK = Blank.INSTANCE;

    record Num(double value) implements Value {}

    record Text(String text) implements Value {}

    enum Blank implements Value { INSTANCE }

    enum Err implements Value {
        DIV0("#DIV/0!"), REF("#REF!"), VALUE("#VALUE!"), CYCLE("#CYCLE!"), PARSE("#PARSE!");

        final String label;

        Err(String label) {
            this.label = label;
        }
    }

    /** The text shown for this value in the output. */
    default String display() {
        return switch (this) {
            case Num n -> formatNumber(n.value());
            case Text t -> t.text();
            case Blank b -> "";
            case Err e -> e.label;
        };
    }

    /** Integers below 1e15 in full; anything else rounded to 10 significant digits, without trailing zeros. */
    static String formatNumber(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
        return BigDecimal.valueOf(v)
                .round(new MathContext(10, RoundingMode.HALF_UP))
                .stripTrailingZeros()
                .toPlainString();
    }
}
