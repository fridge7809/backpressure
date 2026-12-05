package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class Main {
    private static final String USAGE = """
            usage: java -jar app.jar eval <sheet.csv>
                   java -jar app.jar apply <sheet.csv> <edits.txt>""";

    public static void main(String[] args) {
        String output;
        try {
            if (args.length == 2 && args[0].equals("eval")) {
                output = Sheet.fromCsv(Csv.parse(read(args[1]))).render();
            } else if (args.length == 3 && args[0].equals("apply")) {
                output = apply(read(args[1]), read(args[2]));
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

    private static String apply(String csv, String editsText) {
        List<Edit> edits = Edit.parseAll(editsText);
        Sheet sheet = Sheet.fromCsv(Csv.parse(csv));
        StringBuilder out = new StringBuilder();
        for (Edit edit : edits) {
            switch (edit) {
                case Edit.Assign a -> sheet.set(a.cell(), a.content());
                case Edit.Query q -> out.append(sheet.display(q.cell())).append('\n');
            }
        }
        return out.append(sheet.render()).toString();
    }

    private static String read(String path) {
        try {
            return Files.readString(Path.of(path));
        } catch (IOException e) {
            throw new InputException("cannot read " + path + ": " + e.getMessage());
        }
    }
}
