package app;

import java.util.regex.Pattern;

/**
 * The content of a non-empty cell. A formula that parses has an expression and canonical source text; any other
 * content has the constant value it shows (a parse error shows #PARSE! and keeps its source text as written).
 */
record Cell(String source, Expr formula, Value constant) {
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+(\\.[0-9]+)?");

    /** The cell for the given content, or null when the content is empty. */
    static Cell parse(String content) {
        if (content.isEmpty()) return null;
        if (content.startsWith("=")) {
            try {
                return ofFormula(Parser.parse(content.substring(1)));
            } catch (Parser.ParseException e) {
                return new Cell(content, null, Value.Err.PARSE);
            }
        }
        if (NUMBER.matcher(content).matches()) return new Cell(content, null, new Value.Num(Double.parseDouble(content)));
        return new Cell(content, null, new Value.Text(content));
    }

    static Cell ofFormula(Expr formula) {
        return new Cell("=" + Formulas.print(formula), formula, null);
    }

    boolean isFormula() {
        return formula != null;
    }
}
