package app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A cell position: 1-based row and column. */
record Addr(int row, int col) {
    static final int MAX_ROW = 1_048_576;
    static final int MAX_COL = 16_384;
    private static final Pattern PLAIN = Pattern.compile("([A-Za-z]+)([0-9]+)");

    static boolean inLimits(int row, int col) {
        return row >= 1 && row <= MAX_ROW && col >= 1 && col <= MAX_COL;
    }

    /** Parses a reference without '$', such as "b12"; null if it is not one or lies outside the sheet. */
    static Addr parse(String text) {
        Matcher m = PLAIN.matcher(text);
        if (!m.matches()) return null;
        int row = rowNumber(m.group(2));
        int col = columnNumber(m.group(1));
        return inLimits(row, col) ? new Addr(row, col) : null;
    }

    /** Column letters as a number; anything past MAX_COL is reported as MAX_COL + 1. */
    static int columnNumber(String letters) {
        int n = 0;
        for (int i = 0; i < letters.length(); i++) {
            n = n * 26 + (Character.toUpperCase(letters.charAt(i)) - 'A' + 1);
            if (n > MAX_COL) return MAX_COL + 1;
        }
        return n;
    }

    /** Row digits as a number; anything past MAX_ROW is reported as MAX_ROW + 1. */
    static int rowNumber(String digits) {
        long n = 0;
        for (int i = 0; i < digits.length(); i++) {
            n = n * 10 + (digits.charAt(i) - '0');
            if (n > MAX_ROW) return MAX_ROW + 1;
        }
        return (int) n;
    }

    static String columnName(int col) {
        StringBuilder sb = new StringBuilder();
        for (int c = col; c > 0; c = (c - 1) / 26) sb.append((char) ('A' + (c - 1) % 26));
        return sb.reverse().toString();
    }

    @Override
    public String toString() {
        return columnName(col) + row;
    }
}
