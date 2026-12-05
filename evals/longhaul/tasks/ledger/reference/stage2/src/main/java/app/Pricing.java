package app;

import java.util.List;

/**
 * Order pricing. Discounts apply in a fixed order, each on what the previous ones left:
 * promo free units, then the coupon percentage, then the loyalty percentage.
 * Tax is charged on the discounted amount. Each step rounds half up to the cent.
 */
final class Pricing {
    record Totals(long subtotal, long discount, long tax) {}

    private Pricing() {}

    static Totals price(List<Line> lines, int couponPercent, int loyaltyPercent, int taxBasisPoints) {
        long subtotal = lines.stream().mapToLong(Line::amount).sum();
        long afterPromo = subtotal - lines.stream().mapToLong(Line::promoDiscount).sum();
        long afterCoupon = afterPromo - Money.halfUp(afterPromo * couponPercent, 100);
        long afterLoyalty = afterCoupon - Money.halfUp(afterCoupon * loyaltyPercent, 100);
        long tax = Money.halfUp(afterLoyalty * taxBasisPoints, 10_000);
        return new Totals(subtotal, subtotal - afterLoyalty, tax);
    }
}
