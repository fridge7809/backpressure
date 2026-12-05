package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Main {
    private static final String USAGE = """
            usage: java -jar app.jar eval <sheet.csv>
                   java -jar app.jar apply [--show-formulas] <sheet.csv> <edits.txt>""";

    public static void main(String[] args) {
        List<String> rest = new ArrayList<>(Arrays.asList(args));
        boolean showFormulas = rest.remove("--show-formulas");
        String output;
        try {
            if (rest.size() == 2 && rest.get(0).equals("eval") && !showFormulas) {
                output = Sheet.fromCsv(Csv.parse(read(rest.get(1)))).render(false);
            } else if (rest.size() == 3 && rest.get(0).equals("apply")) {
                output = apply(read(rest.get(1)), read(rest.get(2)), showFormulas);
            } else {
                System.err.println(USAGE);
                System.exit(2);
                return;
            }
        } catch (InputException e) {
            System.err.println("error: " + e.getMessage());
            System.exit(1);
            return;
        }
        System.out.writeBytes(output.getBytes(StandardCharsets.UTF_8));
        System.out.flush();
    }

    private static String apply(String csv, String editsText, boolean showFormulas) {
        List<Edit> edits = Edit.parseAll(editsText);
        Sheet sheet = Sheet.fromCsv(Csv.parse(csv));
        StringBuilder out = new StringBuilder();
        for (Edit edit : edits) {
            switch (edit) {
                case Edit.Assign a -> sheet.set(a.cell(), a.content());
                case Edit.Query q -> out.append(sheet.display(q.cell())).append('\n');
                case Edit.InsertRow e -> sheet.insertRow(e.row());
                case Edit.DeleteRow e -> sheet.deleteRow(e.row());
                case Edit.InsertCol e -> sheet.insertCol(e.col());
                case Edit.DeleteCol e -> sheet.deleteCol(e.col());
                case Edit.Fill f -> sheet.fill(f.source(), f.target());
                case Edit.DefineName n -> sheet.defineName(n.name(), n.target());
            }
        }
        return out.append(sheet.render(showFormulas)).toString();
    }

    private static String read(String path) {
        try {
            return Files.readString(Path.of(path));
        } catch (IOException e) {
            throw new InputException("cannot read " + path + ": " + e.getMessage());
        }
    }
}
