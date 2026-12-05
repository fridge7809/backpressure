package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Reads road graph CSV files: a header row, then one directed edge per line. */
final class GraphCsv {
    static final String HEADER = "from,to,distance_m";
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    private GraphCsv() {
    }

    static RoadGraph read(Path file) throws InputException {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new InputException("cannot read " + file);
        }
        if (lines.isEmpty() || !lines.get(0).strip().equals(HEADER)) {
            throw new InputException("line 1: expected header '" + HEADER + "'");
        }
        List<long[]> rows = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) {
                continue;
            }
            int lineNo = i + 1;
            String[] f = line.split(",", -1);
            if (f.length != 3) {
                throw new InputException("line " + lineNo + ": expected 3 fields, got " + f.length);
            }
            rows.add(new long[] {
                number(f[0], Long.MAX_VALUE, "from", lineNo),
                number(f[1], Long.MAX_VALUE, "to", lineNo),
                number(f[2], Integer.MAX_VALUE, "distance_m", lineNo)});
        }
        return toGraph(rows);
    }

    private static long number(String field, long max, String column, int lineNo) throws InputException {
        if (DIGITS.matcher(field).matches() && field.length() <= 18) {
            long value = Long.parseLong(field);
            if (value <= max) {
                return value;
            }
        }
        throw new InputException("line " + lineNo + ": " + column + " must be a non-negative integer, got '" + field + "'");
    }

    private static RoadGraph toGraph(List<long[]> rows) {
        int m = rows.size();
        long[] endpoints = new long[2 * m];
        for (int e = 0; e < m; e++) {
            endpoints[2 * e] = rows.get(e)[0];
            endpoints[2 * e + 1] = rows.get(e)[1];
        }
        long[] ids = Arrays.stream(endpoints).sorted().distinct().toArray();
        int[] from = new int[m];
        int[] to = new int[m];
        int[] distance = new int[m];
        for (int e = 0; e < m; e++) {
            long[] row = rows.get(e);
            from[e] = Arrays.binarySearch(ids, row[0]);
            to[e] = Arrays.binarySearch(ids, row[1]);
            distance[e] = (int) row[2];
        }
        return new RoadGraph(ids, from, to, distance);
    }
}
