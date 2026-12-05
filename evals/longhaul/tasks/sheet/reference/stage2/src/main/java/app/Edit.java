package app;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One line of an edits file. */
sealed interface Edit {
    record Assign(Addr cell, String content) implements Edit {}

    record Query(Addr cell) implements Edit {}

    Pattern ASSIGN = Pattern.compile("([^\\s:]+)\\s*:=(.*)");
    Pattern QUERY = Pattern.compile("\\?\\s+(\\S+)");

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
}
