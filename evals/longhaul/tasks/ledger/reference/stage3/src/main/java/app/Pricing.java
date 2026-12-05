package app;

/**
 * Per-line pricing. On each line, discounts apply in a fixed order, each on what the previous
 * ones left: promo free units, then the coupon percentage, then the loyalty percentage. Tax is
 * charged on the line's discounted amount. Each step rounds half to even, to the cent.
 */
final class Pricing {
    private Pricing() {}

    static Line price(String sku, int qty, long unit, int free, int couponPercent, int loyaltyPercent, int taxBasisPoints) {
        long afterPromo = (long) (qty - free) * unit;
        long afterCoupon = afterPromo - Money.halfEven(afterPromo * couponPercent, 100);
        long taxable = afterCoupon - Money.halfEven(afterCoupon * loyaltyPercent, 100);
        long tax = Money.halfEven(taxable * taxBasisPoints, 10_000);
        return new Line(sku, qty, unit, free, new Line.Breakdown(qty * unit - taxable, tax));
    }
}
