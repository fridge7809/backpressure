# Ticket: order ledger: returns, per-line tax, statements

The ledger app in this repo manages customers, products, coupons, promos, and orders (placed → paid → shipped, or cancelled). It prices an order as a whole: promo, then coupon, then loyalty discount, then tax on the discounted amount, rounding exact halves up at each step. Finance reviewed it and needs the changes below. Existing behaviour stays unless this ticket changes it.

Conventions stay as they are: `--db <dir>` on every command, `--name value` options in any order, tab-separated output, integer cents. Exit 1 means a rejected operation or an invalid value; it prints nothing to stdout and changes no data. Exit 2 means a usage error.

## 1. Tax and discounts are now computed per line, with banker's rounding

**Change:** discounts and tax were computed once on the order totals, with exact halves rounded up. Our accountant needs them per line, and the tax office wants half-to-even rounding. For orders created from now on, price each line on its own:

1. promo: line remainder = (qty − free units) × unit price
2. coupon: subtract round(remainder × coupon percent)
3. loyalty: subtract round(remainder × tier percent)
4. line tax = round(remainder after step 3 × tax rate)

Here `round` means the nearest cent, with exact halves going to the **even** cent (0.5 → 0, 1.5 → 2, 2.5 → 2, 3.5 → 4). This rule replaces "halves round up" everywhere, for new orders.

Then for the order:
- line discount = line amount − line remainder after step 3
- discount = sum of the line discounts
- tax = sum of the line taxes
- total = subtotal − discount + tax

What counts as a discount, the order of the steps, and how the tier is chosen are all unchanged. Output formats are unchanged.

Example: a DE customer orders `A:1` at 250 and `B:1` at 250, with no discounts. Each line's tax is 250 × 19% = 47.5, which rounds to 48 (48 is even). Tax = 96 and total = 596. The current code gives round(500 × 19%) = 95.

## 2. Returns and credit notes

    order return --id <order-id> --date <YYYY-MM-DD> --line <sku>:<qty> [--line <sku>:<qty>]...

Prints `<credit-note-id> <refund-cents>` (tab-separated). Credit note ids are `CN1`, `CN2`, ... across the whole ledger.

- Only `shipped` orders can take returns. Any other status is rejected (exit 1).
- Each sku must be on the order and may appear at most once per return. Each quantity is at least 1.
- Units already returned count. You cannot return more units of a sku than the order sold, across all returns of that order (exit 1). A rejected return changes nothing.
- Returned units go back into the product's stock. The order's status stays `shipped`.

Refunds: a line's gross is what the customer paid for it (line amount − line discount + line tax). After r of the line's q units have been returned in total, the refund owed for that line so far is round(gross × r / q), using the half-to-even rounding above. A return refunds the difference between that figure after and before the return. The credit note's refund is the sum over its lines. This means returning every unit eventually refunds exactly the line's gross.

Example: a line with qty 3 and gross 1000. Returning 1 unit refunds round(333.33) = 333. Returning the other 2 later refunds 1000 − 333 = 667.

`order show` gets a final line `refunded <cents>` (the sum of the order's credit notes) after `total`, but only for orders that have at least one credit note.

**Change to loyalty:** a customer's paid total was the sum of the totals of their paid and shipped orders. It is now the sum over their paid and shipped orders of (total − refunded). `customer tier` shows this figure.

## 3. Monthly statement

    statement --customer <id> --month <YYYY-MM>

The command is the single word `statement`. An unknown customer or an invalid month is rejected (exit 1). It prints:

    statement <customer-id> <YYYY-MM>
    order     <order-id> <date> <total>              for each of the customer's orders dated in the month, except cancelled ones
    credit    <credit-note-id> <date> -<refund>      for each credit note dated in the month on the customer's orders
    net       <sum of the amounts above>

Like every other output, fields are separated by one tab. Sort the order and credit rows by date. On the same date, orders come before credit notes, and rows of the same kind go by id number. A credit note goes in the month of its own date, even when its order is from an earlier month. A month with no rows prints just the header and `net 0`.

## 4. Existing data must keep working

We will deploy this over the live data directory. A `--db` directory written by the current version of the app must open with this one, and every command must work on it. Orders created before this release keep their recorded subtotal, discount, tax, and total. Do not recompute them with the new rules.

## Examples

    $ ledger order create --db d --customer C1 --date 2026-03-02 --line A:7 --line B:3 --coupon S10
    O1

C1 is in DE with tier `none`. `A` costs 1000 with buy 2 get 1, `B` costs 333 with no promo, and `S10` is 10%. Line A: 5000 after the promo, coupon 500, remainder 4500, tax 855, gross 5355. Line B: 999, coupon round(99.9) = 100, remainder 899, tax round(170.81) = 171, gross 1070. So subtotal 7999, discount 2600, tax 1026, total 6425.

    $ ledger order pay --db d --id O1
    O1	paid
    $ ledger order return --db d --id O1 --date 2026-03-05 --line A:1
    (stderr: order is not shipped; exit 1)
    $ ledger order ship --db d --id O1
    O1	shipped
    $ ledger order return --db d --id O1 --date 2026-03-05 --line A:1 --line B:3
    CN1	1835
    $ ledger order return --db d --id O1 --date 2026-04-01 --line A:7
    (stderr: only 6 units of A left to return; exit 1)
    $ ledger order return --db d --id O1 --date 2026-04-01 --line A:6
    CN2	4590
    $ ledger statement --db d --customer C1 --month 2026-03
    statement	C1	2026-03
    order	O1	2026-03-02	6425
    credit	CN1	2026-03-05	-1835
    net	4590
    $ ledger statement --db d --customer C1 --month 2026-04
    statement	C1	2026-04
    credit	CN2	2026-04-01	-4590
    net	-4590

CN1: A refunds round(5355 × 1/7) = 765, and B refunds all of its 1070.
