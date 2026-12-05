package shop;

import java.util.List;

/** Prices a cart. Amounts are in cents. */
public class PriceCalculator {

    public record Line(String sku, int unitCents, int qty) {}

    public int subtotal(List<Line> lines) {
        int sum = 0;
        for (Line line : lines) {
            sum += line.unitCents() * line.qty();
        }
        return sum;
    }

    public int shipping(int subtotalCents) {
        return subtotalCents >= 5000 ? 0 : 495;
    }

    public int total(List<Line> lines) {
        int subtotal = subtotal(lines);
        return subtotal + shipping(subtotal);
    }
}
