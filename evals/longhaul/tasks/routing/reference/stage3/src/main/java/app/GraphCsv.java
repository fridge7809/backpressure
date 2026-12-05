package app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Reads road graph CSV files in the current five-column format or the older three-column one. */
final class GraphCsv {
    static final String HEADER = "from,to,distance_m,time_s,road_class";
    static final String LEGACY_HEADER = "from,to,distance_m";
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    private static final double LEGACY_SPEED_M_PER_S = 13.9;

    private GraphCsv() {
    }

    static RoadGraph read(Path file) throws InputException {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new InputException("cannot read " + file);
        }
        if (lines.isEmpty()) {
            throw new InputException("line 1: missing header");
        }
        String header = lines.get(0).strip();
        boolean legacy = header.equals(LEGACY_HEADER);
        if (!legacy && !header.equals(HEADER)) {
            throw new InputException("line 1: expected header '" + HEADER + "' or '" + LEGACY_HEADER + "'");
        }
        int columns = legacy ? 3 : 5;
        List<long[]> rows = new ArrayList<>();
        List<RoadClass> classes = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) {
                continue;
            }
            int lineNo = i + 1;
            String[] f = line.split(",", -1);
            if (f.length != columns) {
                throw new InputException("line " + lineNo + ": expected " + columns + " fields, got " + f.length);
            }
            long from = number(f[0], Long.MAX_VALUE, "from", lineNo);
            long to = number(f[1], Long.MAX_VALUE, "to", lineNo);
            long distance = number(f[2], Integer.MAX_VALUE, "distance_m", lineNo);
            long time;
            RoadClass roadClass;
            if (legacy) {
                time = Math.round(distance / LEGACY_SPEED_M_PER_S);
                roadClass = RoadClass.PRIMARY;
            } else {
                time = number(f[3], Integer.MAX_VALUE, "time_s", lineNo);
                roadClass = RoadClass.parse(f[4]);
                if (roadClass == null) {
                    throw new InputException("line " + lineNo + ": unknown road_class '" + f[4] + "'");
                }
            }
            rows.add(new long[] {from, to, distance, time});
            classes.add(roadClass);
        }
        return toGraph(rows, classes);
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

    private static RoadGraph toGraph(List<long[]> rows, List<RoadClass> classes) {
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
        int[] time = new int[m];
        for (int e = 0; e < m; e++) {
            long[] row = rows.get(e);
            from[e] = Arrays.binarySearch(ids, row[0]);
            to[e] = Arrays.binarySearch(ids, row[1]);
            distance[e] = (int) row[2];
            time[e] = (int) row[3];
        }
        return new RoadGraph(ids, from, to, distance, time, classes.toArray(new RoadClass[0]));
    }
}
