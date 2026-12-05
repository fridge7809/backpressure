package app;

import java.time.LocalDate;
import java.util.List;

final class Customer {
    final String id;
    String name;
    String country;

    Customer(String id, String name, String country) {
        this.id = id;
        this.name = name;
        this.country = country;
    }

    String row() { return id + "\t" + name + "\t" + country; }
}

final class Product {
    final String sku;
    String name;
    long price;
    long stock;

    Product(String sku, String name, long price, long stock) {
        this.sku = sku;
        this.name = name;
        this.price = price;
        this.stock = stock;
    }

    String row() { return sku + "\t" + name + "\t" + price + "\t" + stock; }
}

record Coupon(String code, int percent, LocalDate expires) {
    String row() { return code + "\t" + percent + "\t" + expires; }
}

/** Buy {@code buy}, get {@code free} more of the same sku at no charge. */
record Promo(String sku, int buy, int free) {
    int freeUnits(int qty) { return qty / (buy + free) * free; }

    String row() { return sku + "\t" + buy + "\t" + free; }
}

/**
 * One order line; prices and discounts are fixed when the order is created. Orders written
 * before per-line pricing have no breakdown: only their order-level totals were recorded.
 */
record Line(String sku, int qty, long unit, int free, Breakdown breakdown) {
    /** The line's share of the order discount and tax. */
    record Breakdown(long discount, long tax) {}

    long amount() { return qty * unit; }

    /** What the customer paid for this line: discounted amount plus tax. */
    long gross() { return amount() - breakdown.discount() + breakdown.tax(); }

    /** Refund owed after {@code returned} of the line's units have come back, rounded half to even. */
    long refundedAfter(int returned) { return Money.halfEven(gross() * returned, qty); }
}

/** A credit note: units of one shipped order taken back, and the amount refunded for them. */
record CreditNote(int number, int order, java.time.LocalDate date, java.util.Map<String, Integer> units, long amount) {
    String id() { return "CN" + number; }
}

enum Status {
    PLACED, PAID, SHIPPED, CANCELLED;

    String label() { return name().toLowerCase(); }

    static Status parse(String label) { return valueOf(label.toUpperCase()); }
}

enum Tier {
    NONE(0, 0), SILVER(50_000, 2), GOLD(200_000, 5);

    final long threshold;
    final int percent;

    Tier(long threshold, int percent) {
        this.threshold = threshold;
        this.percent = percent;
    }

    static Tier forPaidTotal(long paid) {
        return paid >= GOLD.threshold ? GOLD : paid >= SILVER.threshold ? SILVER : NONE;
    }

    String label() { return name().toLowerCase(); }
}

final class Order {
    final int number;
    final String customer;
    final LocalDate date;
    Status status;
    final List<Line> lines;
    final long subtotal;
    final long discount;
    final long tax;

    Order(int number, String customer, LocalDate date, Status status, List<Line> lines,
          long subtotal, long discount, long tax) {
        this.number = number;
        this.customer = customer;
        this.date = date;
        this.status = status;
        this.lines = List.copyOf(lines);
        this.subtotal = subtotal;
        this.discount = discount;
        this.tax = tax;
    }

    String id() { return "O" + number; }

    long total() { return subtotal - discount + tax; }

    boolean hasBreakdown() { return lines.stream().allMatch(l -> l.breakdown() != null); }

    boolean countsAsPaid() { return status == Status.PAID || status == Status.SHIPPED; }
}
