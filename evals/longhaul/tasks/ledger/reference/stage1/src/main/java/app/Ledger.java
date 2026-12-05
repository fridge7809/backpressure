package app;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Business operations over the database. Validates everything before changing anything. */
final class Ledger {
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern DIGITS = Pattern.compile("[0-9]{1,15}");
    private static final Pattern LINE = Pattern.compile("([A-Za-z0-9_-]+):([0-9]{1,9})");
    private static final Pattern ORDER_ID = Pattern.compile("O([1-9][0-9]{0,8})");

    private final Db db;

    Ledger(Db db) { this.db = db; }

    // ---- customers ----

    Customer addCustomer(String id, String name, String country) {
        requireId(id);
        if (db.customers.containsKey(id)) throw new LedgerException("customer exists: " + id);
        Customer c = new Customer(id, requireText(name), requireCountry(country));
        db.customers.put(id, c);
        return c;
    }

    Customer updateCustomer(String id, String name, String country) {
        Customer c = customer(id);
        String newName = name == null ? c.name : requireText(name);
        String newCountry = country == null ? c.country : requireCountry(country);
        c.name = newName;
        c.country = newCountry;
        return c;
    }

    void deleteCustomer(String id) {
        customer(id);
        if (db.orders.values().stream().anyMatch(o -> o.customer.equals(id)))
            throw new LedgerException("customer has orders: " + id);
        db.customers.remove(id);
    }

    Customer customer(String id) {
        Customer c = db.customers.get(id);
        if (c == null) throw new LedgerException("no such customer: " + id);
        return c;
    }

    String listCustomers() {
        StringBuilder out = new StringBuilder();
        db.customers.values().forEach(c -> out.append(c.row()).append('\n'));
        return out.toString();
    }

    // ---- products ----

    Product addProduct(String sku, String name, String price, String stock) {
        requireId(sku);
        if (db.products.containsKey(sku)) throw new LedgerException("product exists: " + sku);
        Product p = new Product(sku, requireText(name), requireAmount(price), requireAmount(stock));
        db.products.put(sku, p);
        return p;
    }

    Product updateProduct(String sku, String name, String price, String stock) {
        Product p = product(sku);
        String newName = name == null ? p.name : requireText(name);
        long newPrice = price == null ? p.price : requireAmount(price);
        long newStock = stock == null ? p.stock : requireAmount(stock);
        p.name = newName;
        p.price = newPrice;
        p.stock = newStock;
        return p;
    }

    void deleteProduct(String sku) {
        product(sku);
        boolean used = db.orders.values().stream().flatMap(o -> o.lines.stream()).anyMatch(l -> l.sku().equals(sku));
        if (used) throw new LedgerException("product is on an order: " + sku);
        db.products.remove(sku);
    }

    Product product(String sku) {
        Product p = db.products.get(sku);
        if (p == null) throw new LedgerException("no such product: " + sku);
        return p;
    }

    String listProducts() {
        StringBuilder out = new StringBuilder();
        db.products.values().forEach(p -> out.append(p.row()).append('\n'));
        return out.toString();
    }

    // ---- orders ----

    Order createOrder(String customerId, String date, List<String> lineSpecs) {
        Customer c = customer(customerId);
        LocalDate day = requireDate(date);
        List<Line> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String spec : lineSpecs) {
            var m = LINE.matcher(spec);
            if (!m.matches()) throw new LedgerException("bad line (want SKU:QTY): " + spec);
            Product p = product(m.group(1));
            int qty = Integer.parseInt(m.group(2));
            if (qty < 1) throw new LedgerException("quantity must be at least 1: " + spec);
            if (!seen.add(p.sku)) throw new LedgerException("sku listed twice: " + p.sku);
            if (qty > p.stock) throw new LedgerException("insufficient stock for " + p.sku);
            lines.add(new Line(p.sku, qty, p.price));
        }
        long subtotal = lines.stream().mapToLong(Line::amount).sum();
        long tax = Money.halfUp(subtotal * Tax.basisPoints(c.country), 10_000);
        int number = db.nextOrderNumber();
        Order order = new Order(number, c.id, day, "placed", lines, subtotal, tax);
        for (Line l : lines) db.products.get(l.sku()).stock -= l.qty();
        db.orders.put(number, order);
        return order;
    }

    Order order(String id) {
        var m = ORDER_ID.matcher(id);
        Order o = m.matches() ? db.orders.get(Integer.parseInt(m.group(1))) : null;
        if (o == null) throw new LedgerException("no such order: " + id);
        return o;
    }

    String showOrder(String id) {
        Order o = order(id);
        StringBuilder out = new StringBuilder();
        out.append("order\t").append(o.id()).append('\n');
        out.append("customer\t").append(o.customer).append('\n');
        out.append("date\t").append(o.date).append('\n');
        out.append("status\t").append(o.status).append('\n');
        for (Line l : o.lines)
            out.append("line\t").append(l.sku()).append('\t').append(l.qty()).append('\t').append(l.unit())
                    .append('\t').append(l.amount()).append('\n');
        out.append("subtotal\t").append(o.subtotal).append('\n');
        out.append("tax\t").append(o.tax).append('\n');
        out.append("total\t").append(o.total()).append('\n');
        return out.toString();
    }

    String listOrders(String customerId) {
        if (customerId != null) customer(customerId);
        StringBuilder out = new StringBuilder();
        for (Order o : db.orders.values()) {
            if (customerId != null && !o.customer.equals(customerId)) continue;
            out.append(String.join("\t", o.id(), o.customer, o.date.toString(), o.status, String.valueOf(o.total())))
                    .append('\n');
        }
        return out.toString();
    }

    // ---- validation ----

    private static String requireId(String id) {
        if (!ID.matcher(id).matches()) throw new LedgerException("invalid id: " + id);
        return id;
    }

    private static String requireText(String text) {
        if (text.isBlank() || text.contains("\t") || text.contains("\n")) throw new LedgerException("invalid name: " + text);
        return text;
    }

    private static String requireCountry(String country) {
        Tax.basisPoints(country);
        return country;
    }

    private static long requireAmount(String value) {
        if (!DIGITS.matcher(value).matches()) throw new LedgerException("not a non-negative integer: " + value);
        return Long.parseLong(value);
    }

    private static LocalDate requireDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new LedgerException("invalid date (want YYYY-MM-DD): " + value);
        }
    }
}
