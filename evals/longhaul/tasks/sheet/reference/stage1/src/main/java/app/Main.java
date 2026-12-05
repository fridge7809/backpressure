package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Main {
    private static final String USAGE = """
            usage: java -jar app.jar eval <sheet.csv>""";

    public static void main(String[] args) {
        String output;
        try {
            if (args.length == 2 && args[0].equals("eval")) {
                output = Sheet.fromCsv(Csv.parse(read(args[1]))).render();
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

    private static String read(String path) {
        try {
            return Files.readString(Path.of(path));
        } catch (IOException e) {
            throw new InputException("cannot read " + path + ": " + e.getMessage());
        }
    }
}
