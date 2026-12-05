package app;

import java.util.ArrayList;
import java.util.List;

/** The CSV dialect of sheet files: comma-separated, optionally double-quoted fields, one row per line. */
final class Csv {
    private Csv() {}

    /** Splits text into lines, dropping one final newline and any '\r' before a newline. */
    static List<String> lines(String text) {
        List<String> lines = new ArrayList<>();
        if (text.isEmpty()) return lines;
        String body = text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
        for (String line : body.split("\n", -1)) {
            lines.add(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
        }
        return lines;
    }

    static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> lines = lines(text);
        for (int i = 0; i < lines.size(); i++) rows.add(parseLine(lines.get(i), i + 1));
        return rows;
    }

    private static List<String> parseLine(String line, int lineNo) {
        List<String> fields = new ArrayList<>();
        int i = 0;
        while (true) {
            StringBuilder field = new StringBuilder();
            if (i < line.length() && line.charAt(i) == '"') {
                i++;
                while (true) {
                    if (i >= line.length()) throw new InputException("line " + lineNo + ": unterminated quoted field");
                    char c = line.charAt(i++);
                    if (c != '"') {
                        field.append(c);
                    } else if (i < line.length() && line.charAt(i) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        break;
                    }
                }
                if (i < line.length() && line.charAt(i) != ',') {
                    throw new InputException("line " + lineNo + ": text after a closing quote");
                }
            } else {
                while (i < line.length() && line.charAt(i) != ',') field.append(line.charAt(i++));
            }
            fields.add(field.toString());
            if (i >= line.length()) return fields;
            i++;
        }
    }

    /** Quotes a field when it contains a comma or a double quote. */
    static String field(String text) {
        if (text.indexOf(',') < 0 && text.indexOf('"') < 0) return text;
        return '"' + text.replace("\"", "\"\"") + '"';
    }
}
