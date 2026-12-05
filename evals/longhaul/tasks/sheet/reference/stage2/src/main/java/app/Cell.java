package app;

import java.util.regex.Pattern;

/**
 * The content of a non-empty cell, as written. A formula that parses has an expression; any other content has the
 * constant value it shows (a formula that does not parse shows #PARSE!).
 */
record Cell(String source, Expr formula, Value constant) {
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+(\\.[0-9]+)?");

    /** The cell for the given content, or null when the content is empty. */
    static Cell parse(String content) {
        if (content.isEmpty()) return null;
        if (content.startsWith("=")) {
            try {
                return new Cell(content, Parser.parse(content.substring(1)), null);
            } catch (Parser.ParseException e) {
                return new Cell(content, null, Value.Err.PARSE);
            }
        }
        if (NUMBER.matcher(content).matches()) return new Cell(content, null, new Value.Num(Double.parseDouble(content)));
        return new Cell(content, null, new Value.Text(content));
    }

    boolean isFormula() {
        return formula != null;
    }
}
