Add coupon support to `PriceCalculator` in src/main/java/shop/PriceCalculator.java.

Add `public int total(List<Line> lines, String coupon)`:

- `null` or an unknown code: same as `total(lines)`.
- `"SAVE10"`: 10% off the subtotal (rounded down to whole cents) before shipping.
- `"FLAT500"`: 500 cents off the subtotal, never below 0, before shipping.
- `"FREESHIP"`: no shipping charge.

Shipping is still decided by the subtotal before any discount. Keep the existing `total(lines)` working.
