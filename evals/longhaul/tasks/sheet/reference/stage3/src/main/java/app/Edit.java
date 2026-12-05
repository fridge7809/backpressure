package app;

import app.Expr.Fn;
import app.Expr.Range;
import app.Expr.Ref;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One line of an edits file. */
sealed interface Edit {
    record Assign(Addr cell, String content) implements Edit {}

    record Query(Addr cell) implements Edit {}

    record InsertRow(int row) implements Edit {}

    record DeleteRow(int row) implements Edit {}

    record InsertCol(int col) implements Edit {}

    record DeleteCol(int col) implements Edit {}

    record Fill(Addr source, Range target) implements Edit {}

    record DefineName(String name, Range target) implements Edit {}

    Pattern ASSIGN = Pattern.compile("([^\\s:]+)\\s*:=(.*)");
    Pattern QUERY = Pattern.compile("\\?\\s+(\\S+)");
    Pattern ROWS = Pattern.compile("(insert|delete)-row\\s+([1-9][0-9]*)");
    Pattern COLS = Pattern.compile("(insert|delete)-col\\s+([A-Za-z]+)");
    Pattern FILL = Pattern.compile("fill\\s+(\\S+)\\s+(\\S+)");
    Pattern NAME = Pattern.compile("name\\s+(\\S+)\\s*:=\\s*(\\S+)");
    Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    Pattern CELL_LIKE = Pattern.compile("[A-Za-z]+[0-9]+");

    /** Parses a whole edits file; blank lines and lines starting with '#' are skipped. */
    static List<Edit> parseAll(String text) {
        List<Edit> edits = new ArrayList<>();
        List<String> lines = Csv.lines(text);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            Edit edit = parse(line);
            if (edit == null) throw new InputException("line " + (i + 1) + ": malformed edit: " + line);
            edits.add(edit);
        }
        return edits;
    }

    private static Edit parse(String line) {
        Matcher m;
        if ((m = NAME.matcher(line)).matches()) {
            String name = m.group(1);
            Range target = range(m.group(2));
            return isValidName(name) && target != null ? new DefineName(name.toUpperCase(Locale.ROOT), target) : null;
        }
        if ((m = FILL.matcher(line)).matches()) {
            Addr source = Addr.parse(m.group(1));
            Range target = range(m.group(2));
            return source != null && target != null ? new Fill(source, target) : null;
        }
        if ((m = ROWS.matcher(line)).matches()) {
            int row = Addr.rowNumber(m.group(2));
            if (row > Addr.MAX_ROW) return null;
            return m.group(1).equals("insert") ? new InsertRow(row) : new DeleteRow(row);
        }
        if ((m = COLS.matcher(line)).matches()) {
            int col = Addr.columnNumber(m.group(2));
            if (col > Addr.MAX_COL) return null;
            return m.group(1).equals("insert") ? new InsertCol(col) : new DeleteCol(col);
        }
        if ((m = QUERY.matcher(line)).matches()) {
            Addr cell = Addr.parse(m.group(1));
            return cell != null ? new Query(cell) : null;
        }
        if ((m = ASSIGN.matcher(line)).matches()) {
            Addr cell = Addr.parse(m.group(1));
            return cell != null ? new Assign(cell, m.group(2).strip()) : null;
        }
        return null;
    }

    /** "A1" or "A1:B9" as a range; null if malformed. */
    private static Range range(String text) {
        String[] corners = text.split(":", -1);
        if (corners.length > 2) return null;
        Addr a = Addr.parse(corners[0]);
        Addr b = Addr.parse(corners[corners.length - 1]);
        if (a == null || b == null) return null;
        return Range.spanning(new Ref(a.row(), a.col(), false, false), new Ref(b.row(), b.col(), false, false));
    }

    private static boolean isValidName(String name) {
        if (!IDENTIFIER.matcher(name).matches() || CELL_LIKE.matcher(name).matches()) return false;
        for (Fn fn : Fn.values()) {
            if (fn.name().equalsIgnoreCase(name)) return false;
        }
        return true;
    }
}
