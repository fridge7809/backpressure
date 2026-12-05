import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Deterministic road-like test graph: a jittered 150x150 street grid with missing and one-way
 * streets, primary roads every 10th row and column, motorways every 50th, and a few ferries.
 *
 *   java Gen.java <out-dir>     writes large.csv (5 columns) and large-legacy.csv (3 columns)
 */
public class Gen {
    static final int SIDE = 150;
    static final long SEED = 20261205L;

    record Edge(long from, long to, int distance, int time, String roadClass) {}

    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args[0]);
        Random rnd = new Random(SEED);
        int n = SIDE * SIDE;
        long[] id = new long[n];
        List<Integer> perm = new ArrayList<>();
        for (int i = 0; i < n; i++) perm.add(i);
        Collections.shuffle(perm, rnd);
        for (int i = 0; i < n; i++) id[i] = 3L + 7L * perm.get(i);
        double[] x = new double[n], y = new double[n];
        for (int r = 0; r < SIDE; r++) {
            for (int c = 0; c < SIDE; c++) {
                x[r * SIDE + c] = c * 100 + rnd.nextInt(61) - 30;
                y[r * SIDE + c] = r * 100 + rnd.nextInt(61) - 30;
            }
        }
        List<Edge> edges = new ArrayList<>();
        for (int r = 0; r < SIDE; r++) {
            for (int c = 0; c < SIDE; c++) {
                int v = r * SIDE + c;
                if (c + 1 < SIDE) street(edges, rnd, id, x, y, v, v + 1, r % 10 == 0);
                if (r + 1 < SIDE) street(edges, rnd, id, x, y, v, v + SIDE, c % 10 == 0);
            }
        }
        for (int line = 25; line < SIDE; line += 50) {
            for (int k = 0; k + 6 < SIDE; k += 6) {
                motorway(edges, id, x, y, line * SIDE + k, line * SIDE + k + 6);
                motorway(edges, id, x, y, k * SIDE + line, (k + 6) * SIDE + line);
            }
        }
        for (int i = 0; i < 15; i++) {
            int r = rnd.nextInt(SIDE - 20), c = rnd.nextInt(SIDE - 20);
            int a = r * SIDE + c, b = (r + 5 + rnd.nextInt(15)) * SIDE + c + 5 + rnd.nextInt(15);
            int d = (int) Math.round(dist(x, y, a, b));
            edges.add(new Edge(id[a], id[b], d, d / 4 + 600, "ferry"));
            edges.add(new Edge(id[b], id[a], d, d / 4 + 600, "ferry"));
        }
        Collections.shuffle(edges, rnd);
        write(dir.resolve("large.csv"), edges, true);
        write(dir.resolve("large-legacy.csv"), edges, false);
    }

    static double dist(double[] x, double[] y, int a, int b) {
        return Math.hypot(x[a] - x[b], y[a] - y[b]);
    }

    static void street(List<Edge> edges, Random rnd, long[] id, double[] x, double[] y, int a, int b, boolean primary) {
        double p = rnd.nextDouble();
        if (p < 0.06) return;
        int d = (int) Math.round(dist(x, y, a, b) * (1.0 + 0.3 * rnd.nextDouble()));
        String cls = primary ? "primary" : "residential";
        double speed = primary ? 16.0 : 9.0;
        int t1 = (int) Math.round(d / speed * (1.0 + 0.4 * rnd.nextDouble()));
        int t2 = (int) Math.round(d / speed * (1.0 + 0.4 * rnd.nextDouble()));
        boolean oneWay = p < 0.09;
        boolean forward = rnd.nextBoolean();
        if (!oneWay || forward) edges.add(new Edge(id[a], id[b], d, t1, cls));
        if (!oneWay || !forward) edges.add(new Edge(id[b], id[a], d, t2, cls));
    }

    static void motorway(List<Edge> edges, long[] id, double[] x, double[] y, int a, int b) {
        int d = (int) Math.round(dist(x, y, a, b) * 1.02);
        int t = (int) Math.round(d / 30.0);
        edges.add(new Edge(id[a], id[b], d, t, "motorway"));
        edges.add(new Edge(id[b], id[a], d, t, "motorway"));
    }

    static void write(Path file, List<Edge> edges, boolean extended) throws IOException {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (BufferedWriter w = Files.newBufferedWriter(tmp)) {
            w.write(extended ? "from,to,distance_m,time_s,road_class\n" : "from,to,distance_m\n");
            for (Edge e : edges) {
                w.write(e.from + "," + e.to + "," + e.distance);
                if (extended) w.write("," + e.time + "," + e.roadClass);
                w.write('\n');
            }
        }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
