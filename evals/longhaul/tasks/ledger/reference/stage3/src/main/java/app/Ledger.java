package app;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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

    Order createOrder(String customerId, String date, List<String> lineSpecs, String couponCode) {
        Customer c = customer(customerId);
        LocalDate day = requireDate(date);
        int couponPercent = 0;
        if (couponCode != null) {
            Coupon coupon = db.coupons.get(couponCode);
            if (coupon == null) throw new LedgerException("no such coupon: " + couponCode);
            if (day.isAfter(coupon.expires())) throw new LedgerException("coupon expired: " + couponCode);
            couponPercent = coupon.percent();
        }
        int loyaltyPercent = Tier.forPaidTotal(paidTotal(c.id)).percent;
        int taxBasisPoints = Tax.basisPoints(c.country);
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
            Promo promo = db.promos.get(p.sku);
            int free = promo == null ? 0 : promo.freeUnits(qty);
            lines.add(Pricing.price(p.sku, qty, p.price, free, couponPercent, loyaltyPercent, taxBasisPoints));
        }
        long subtotal = lines.stream().mapToLong(Line::amount).sum();
        long discount = lines.stream().mapToLong(l -> l.breakdown().discount()).sum();
        long tax = lines.stream().mapToLong(l -> l.breakdown().tax()).sum();
        Order order = new Order(db.nextOrderNumber(), c.id, day, Status.PLACED, lines, subtotal, discount, tax);
        for (Line l : lines) db.products.get(l.sku()).stock -= l.qty();
        db.orders.put(order.number, order);
        return order;
    }

    /** Moves an order along placed -> paid -> shipped, or cancels it before shipping (restoring stock). */
    Order transition(String id, Status target) {
        Order o = order(id);
        boolean legal = switch (target) {
            case PAID -> o.status == Status.PLACED;
            case SHIPPED -> o.status == Status.PAID;
            case CANCELLED -> o.status == Status.PLACED || o.status == Status.PAID;
            case PLACED -> false;
        };
        if (!legal) throw new LedgerException("cannot move order " + id + " from " + o.status.label() + " to " + target.label());
        if (target == Status.CANCELLED)
            for (Line l : o.lines) {
                Product p = db.products.get(l.sku());
                if (p != null) p.stock += l.qty();
            }
        o.status = target;
        return o;
    }

    /** Takes back units of a shipped order, restocks them, and issues a credit note for the refund. */
    CreditNote returnUnits(String id, List<String> lineSpecs, String date) {
        Order o = order(id);
        LocalDate day = requireDate(date);
        if (o.status != Status.SHIPPED) throw new LedgerException("only shipped orders can be returned: " + id);
        if (!o.hasBreakdown()) throw new LedgerException("order predates per-line pricing and cannot be returned: " + id);
        Map<String, Integer> units = new LinkedHashMap<>();
        for (String spec : lineSpecs) {
            var m = LINE.matcher(spec);
            if (!m.matches()) throw new LedgerException("bad line (want SKU:QTY): " + spec);
            String sku = m.group(1);
            int qty = Integer.parseInt(m.group(2));
            if (qty < 1) throw new LedgerException("quantity must be at least 1: " + spec);
            if (units.put(sku, qty) != null) throw new LedgerException("sku listed twice: " + sku);
        }
        long amount = 0;
        for (var e : units.entrySet()) {
            Line line = o.lines.stream().filter(l -> l.sku().equals(e.getKey())).findFirst()
                    .orElseThrow(() -> new LedgerException("sku not on order " + id + ": " + e.getKey()));
            int before = returnedUnits(o, line.sku());
            int after = before + e.getValue();
            if (after > line.qty()) throw new LedgerException("cannot return more than sold of " + line.sku());
            amount += line.refundedAfter(after) - line.refundedAfter(before);
        }
        units.forEach((sku, qty) -> db.products.get(sku).stock += qty);
        CreditNote note = new CreditNote(db.nextCreditNoteNumber(), o.number, day, units, amount);
        db.creditNotes.put(note.number(), note);
        return note;
    }

    private int returnedUnits(Order o, String sku) {
        return creditNotesOf(o).mapToInt(n -> n.units().getOrDefault(sku, 0)).sum();
    }

    private Stream<CreditNote> creditNotesOf(Order o) {
        return db.creditNotes.values().stream().filter(n -> n.order() == o.number);
    }

    private long refunded(Order o) {
        return creditNotesOf(o).mapToLong(CreditNote::amount).sum();
    }

    // ---- statement ----

    private record Entry(LocalDate date, int kind, int number, String row, long amount) {}

    /** The customer's non-cancelled orders and credit notes dated in the month, in date order. */
    String statement(String customerId, String month) {
        customer(customerId);
        YearMonth ym;
        try {
            ym = YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new LedgerException("invalid month (want YYYY-MM): " + month);
        }
        List<Entry> entries = new ArrayList<>();
        for (Order o : db.orders.values()) {
            if (!o.customer.equals(customerId)) continue;
            if (o.status != Status.CANCELLED && YearMonth.from(o.date).equals(ym))
                entries.add(new Entry(o.date, 0, o.number, "order\t" + o.id() + "\t" + o.date + "\t" + o.total(), o.total()));
            creditNotesOf(o).filter(n -> YearMonth.from(n.date()).equals(ym)).forEach(n -> entries.add(
                    new Entry(n.date(), 1, n.number(), "credit\t" + n.id() + "\t" + n.date() + "\t" + -n.amount(), -n.amount())));
        }
        entries.sort(Comparator.comparing(Entry::date).thenComparingInt(Entry::kind).thenComparingInt(Entry::number));
        StringBuilder out = new StringBuilder("statement\t" + customerId + "\t" + ym + "\n");
        entries.forEach(e -> out.append(e.row()).append('\n'));
        out.append("net\t").append(entries.stream().mapToLong(Entry::amount).sum()).append('\n');
        return out.toString();
    }

    // ---- discounts ----

    Coupon addCoupon(String code, String percent, String expires) {
        requireId(code);
        if (db.coupons.containsKey(code)) throw new LedgerException("coupon exists: " + code);
        long pct = requireAmount(percent);
        if (pct < 1 || pct > 100) throw new LedgerException("percent must be 1..100: " + percent);
        Coupon k = new Coupon(code, (int) pct, requireDate(expires));
        db.coupons.put(code, k);
        return k;
    }

    Promo addPromo(String sku, String buy, String free) {
        product(sku);
        long b = requireAmount(buy);
        long f = requireAmount(free);
        if (b < 1 || f < 1 || b > 1000 || f > 1000) throw new LedgerException("buy and free must be 1..1000");
        Promo promo = new Promo(sku, (int) b, (int) f);
        db.promos.put(sku, promo);
        return promo;
    }

    /** Sum of the totals of the customer's paid and shipped orders, less what was refunded on them. */
    long paidTotal(String customerId) {
        return db.orders.values().stream()
                .filter(o -> o.customer.equals(customerId) && o.countsAsPaid())
                .mapToLong(o -> o.total() - refunded(o)).sum();
    }

    String tier(String customerId) {
        customer(customerId);
        long paid = paidTotal(customerId);
        return customerId + "\t" + Tier.forPaidTotal(paid).label() + "\t" + paid + "\n";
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
        out.append("status\t").append(o.status.label()).append('\n');
        for (Line l : o.lines)
            out.append("line\t").append(l.sku()).append('\t').append(l.qty()).append('\t').append(l.unit())
                    .append('\t').append(l.amount()).append('\n');
        out.append("subtotal\t").append(o.subtotal).append('\n');
        if (o.discount > 0) out.append("discount\t").append(o.discount).append('\n');
        out.append("tax\t").append(o.tax).append('\n');
        out.append("total\t").append(o.total()).append('\n');
        if (creditNotesOf(o).findAny().isPresent()) out.append("refunded\t").append(refunded(o)).append('\n');
        return out.toString();
    }

    String listOrders(String customerId) {
        if (customerId != null) customer(customerId);
        StringBuilder out = new StringBuilder();
        for (Order o : db.orders.values()) {
            if (customerId != null && !o.customer.equals(customerId)) continue;
            out.append(String.join("\t", o.id(), o.customer, o.date.toString(), o.status.label(), String.valueOf(o.total())))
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
