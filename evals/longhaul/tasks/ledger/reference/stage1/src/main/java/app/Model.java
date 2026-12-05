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

/** One order line; the unit price is captured when the order is created. */
record Line(String sku, int qty, long unit) {
    long amount() { return qty * unit; }
}

final class Order {
    final int number;
    final String customer;
    final LocalDate date;
    String status;
    final List<Line> lines;
    final long subtotal;
    final long tax;

    Order(int number, String customer, LocalDate date, String status, List<Line> lines, long subtotal, long tax) {
        this.number = number;
        this.customer = customer;
        this.date = date;
        this.status = status;
        this.lines = List.copyOf(lines);
        this.subtotal = subtotal;
        this.tax = tax;
    }

    String id() { return "O" + number; }

    long total() { return subtotal + tax; }
}
