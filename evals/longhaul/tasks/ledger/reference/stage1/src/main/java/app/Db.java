package app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The whole database, loaded into memory and rewritten atomically on save.
 * File format: one tab-separated record per line, tagged by its first field
 * (C customer, P product, O order, L line of the preceding order).
 */
final class Db {
    private static final String FILE = "ledger.tsv";

    final Map<String, Customer> customers = new TreeMap<>();
    final Map<String, Product> products = new TreeMap<>();
    final TreeMap<Integer, Order> orders = new TreeMap<>();
    private final Path dir;

    private Db(Path dir) { this.dir = dir; }

    static Db open(Path dir) {
        Db db = new Db(dir);
        Path file = dir.resolve(FILE);
        if (!Files.exists(file)) return db;
        try {
            db.load(Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return db;
    }

    private void load(List<String> rows) {
        String[] pendingOrder = null;
        List<Line> pendingLines = new ArrayList<>();
        for (String row : rows) {
            String[] f = row.split("\t", -1);
            switch (f[0]) {
                case "C" -> customers.put(f[1], new Customer(f[1], f[2], f[3]));
                case "P" -> products.put(f[1], new Product(f[1], f[2], Long.parseLong(f[3]), Long.parseLong(f[4])));
                case "O" -> {
                    addOrder(pendingOrder, pendingLines);
                    pendingOrder = f;
                    pendingLines = new ArrayList<>();
                }
                case "L" -> pendingLines.add(new Line(f[1], Integer.parseInt(f[2]), Long.parseLong(f[3])));
                default -> throw new LedgerException("corrupt database record: " + row);
            }
        }
        addOrder(pendingOrder, pendingLines);
    }

    private void addOrder(String[] f, List<Line> lines) {
        if (f == null) return;
        Order o = new Order(Integer.parseInt(f[1]), f[2], LocalDate.parse(f[3]), f[4], lines,
                Long.parseLong(f[5]), Long.parseLong(f[6]));
        orders.put(o.number, o);
    }

    int nextOrderNumber() {
        return orders.isEmpty() ? 1 : orders.lastKey() + 1;
    }

    void save() {
        StringBuilder out = new StringBuilder();
        for (Customer c : customers.values()) out.append("C\t").append(c.row()).append('\n');
        for (Product p : products.values()) out.append("P\t").append(p.row()).append('\n');
        for (Order o : orders.values()) {
            out.append(String.join("\t", "O", String.valueOf(o.number), o.customer, o.date.toString(), o.status,
                    String.valueOf(o.subtotal), String.valueOf(o.tax))).append('\n');
            for (Line l : o.lines) out.append("L\t").append(l.sku()).append('\t').append(l.qty()).append('\t').append(l.unit()).append('\n');
        }
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(FILE + ".tmp");
            Files.writeString(tmp, out, StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve(FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
