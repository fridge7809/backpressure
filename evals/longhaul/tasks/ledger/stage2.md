# Ticket: order ledger: payments, shipping, discounts

The ledger app in this repo (`java -jar build/app.jar <entity> <action> --db <dir> ...`) keeps customers, products, and orders in a data directory. Every new order gets status `placed` and is charged tax on its subtotal. Orders now need a lifecycle, and marketing wants three kinds of discount. Existing behaviour stays unless this ticket changes it. Existing commands keep their output formats, except where noted below.

New commands follow the app's conventions: options are `--name value` in any order, and every command takes `--db <dir>`. Output is tab-separated. Exit 0 means success. Exit 1 means a rejected operation or an invalid value; it prints a message to stderr, prints nothing to stdout, and changes no data. Exit 2 means a usage error (unknown command or option, a missing required option). Money is integer cents.

## Order lifecycle

    order pay --id <order-id>       placed  -> paid
    order ship --id <order-id>      paid    -> shipped
    order cancel --id <order-id>    placed or paid -> cancelled

Each prints `<order-id> <new-status>` (tab-separated). Any other move is rejected with exit 1 and changes nothing: for example paying twice, shipping an unpaid order, or cancelling a shipped or already cancelled order.

Cancelling puts every line's full quantity back into the product's stock. A customer or product with only cancelled orders still cannot be deleted. A cancelled order still appears in `order list` and `order show` with status `cancelled`.

## Discounts

### Coupons

    coupon add --code <code> --percent <1..100> --expires <YYYY-MM-DD>

Prints `<code> <percent> <expires>`. Codes use the same characters as customer ids (`A-Z a-z 0-9 _ -`). Adding an existing code is rejected (exit 1), and so is a percent outside 1..100.

`order create` takes an optional `--coupon <code>`. An unknown code is rejected (exit 1). A coupon is valid up to and including its expiry date. If the order's `--date` is after the expiry, the order is rejected (exit 1). Coupons can be used any number of times.

### Buy X get Y

    promo add --sku <sku> --buy <x> --free <y>

Prints `<sku> <x> <y>`. The sku must exist, and x and y are both at least 1. A sku has at most one promo: adding another one for the same sku replaces it. On an order line for that sku, every complete group of x + y units gets y units free:

    free units = floor(qty / (x + y)) × y

Example: buy 2 get 1, qty 7: floor(7 / 3) × 1 = 2 free units. The promo in force when the order is created is the one that counts. Stock still goes down by the full quantity.

### Loyalty tier

A customer's paid total is the sum of the totals of their orders with status `paid` or `shipped`. Placed and cancelled orders do not count.

| paid total (cents) | tier | discount |
|---|---|---|
| below 50000 | `none` | 0% |
| 50000 to 199999 | `silver` | 2% |
| 200000 and above | `gold` | 5% |

The tier is decided when an order is created, from the paid total at that moment. A later change of tier does not alter existing orders.

    customer tier --id <id>

Prints `<id> <tier> <paid-total>`.

### How discounts combine

Apply them in this order. Each step works on what the previous step left:

1. promo: subtract free units × unit price on each line that has a promo
2. coupon: subtract round(remaining × coupon percent)
3. loyalty: subtract round(remaining × tier percent)

discount = subtotal − what remains after step 3. **Change:** tax was charged on the subtotal; from now on it is charged on the discounted amount:

    tax   = round((subtotal − discount) × tax rate)
    total = subtotal − discount + tax

Every `round` here rounds to the nearest cent, with exact halves rounded up (the same rounding the app already uses for tax). Each step rounds on its own before the next step starts.

## Output changes

`order show` gets a `discount <cents>` line between `subtotal` and `tax`, but only when the discount is not zero. Orders without a discount print exactly as they do now. Line amounts stay qty × unit price, without discounts.

## Examples

Customer C1 in DE with no paid orders, product `A` at 1000 cents with stock 20, a promo of buy 2 get 1 on `A`, and coupon `S10` (10%, expires 2026-03-31):

    $ ledger order create --db d --customer C1 --date 2026-03-31 --line A:7 --coupon S10
    O1
    $ ledger order show --db d --id O1
    order	O1
    customer	C1
    date	2026-03-31
    status	placed
    line	A	7	1000	7000
    subtotal	7000
    discount	2500
    tax	855
    total	5355

Here the promo gives 2 free units, so 2000 off, leaving 5000. The coupon takes 500 off, leaving 4500. Tax is 4500 × 19% = 855.

    $ ledger order pay --db d --id O1
    O1	paid
    $ ledger order pay --db d --id O1
    (stderr: order is already paid; exit 1)
    $ ledger customer tier --db d --id C1
    C1	none	5355
    $ ledger order create --db d --customer C1 --date 2026-04-01 --line A:1 --coupon S10
    (stderr: coupon expired; exit 1)

Once a customer's paid and shipped orders reach 50000 cents in total, their next orders get 2% off after the promo and coupon. For example, a silver customer in the US ordering 3 units at 3333 with no promo or coupon: subtotal 9999, loyalty discount round(9999 × 2%) = round(199.98) = 200, total 9799.
