# Ticket: order ledger, part 1: customers, products, orders

We need a small command-line ledger for our shop: customers, products, and orders with tax. It replaces a spreadsheet, so the numbers must be exact. More tickets follow (payments, discounts, returns), so expect the rules to grow.

## Storage

There is no database server. Every command takes `--db <dir>` and keeps its data in files inside that directory, in a format you choose (JDK only, no libraries). Each command is a separate `java -jar` run, so data must survive between runs. Create the directory if it does not exist. A command that fails must leave the data unchanged.

## Command line

    java -jar build/app.jar <entity> <action> --db <dir> [--option value]...

Options come after the two command words, in any order. Each takes exactly one value. `--line` may repeat; every other option appears at most once.

Exit codes:
- `2` (usage error): unknown command, unknown option, an option without a value, a repeated option (other than `--line`), or a missing required option.
- `1` (rejected): an invalid value, an unknown id, or a rule below says no. Print a message to stderr and nothing to stdout.
- `0`: success.

Values:
- ids and skus: one or more of `A-Z a-z 0-9 _ -`.
- names: any non-blank text without tabs or newlines.
- money: integer cents, digits only (`1999` means 19.99). Stock and quantities: digits only. No negative numbers anywhere.
- dates: `YYYY-MM-DD`, a real calendar date.
- country: one of the codes in the tax table below.

Output is tab-separated (TSV): one record per line, fields separated by a single tab, every line ending in a newline.

## Customers

| command | prints on success |
|---|---|
| `customer add --id <id> --name <name> --country <cc>` | the customer record |
| `customer update --id <id> [--name <name>] [--country <cc>]` | the updated record |
| `customer delete --id <id>` | nothing |
| `customer show --id <id>` | the customer record |
| `customer list` | every customer record, sorted by id (plain string order) |

Customer record: `<id> <name> <country>`.

- Adding an id that exists is rejected (exit 1).
- A customer who has any order cannot be deleted (exit 1).
- Changing a customer's country affects only orders created afterwards.

## Products

| command | prints on success |
|---|---|
| `product add --sku <sku> --name <name> --price <cents> --stock <n>` | the product record |
| `product update --sku <sku> [--name <name>] [--price <cents>] [--stock <n>]` | the updated record |
| `product delete --sku <sku>` | nothing |
| `product show --sku <sku>` | the product record |
| `product list` | every product record, sorted by sku (plain string order) |

Product record: `<sku> <name> <price> <stock>`.

- Adding a sku that exists is rejected (exit 1).
- A product that appears on any order cannot be deleted (exit 1).
- Changing a price affects only orders created afterwards. An order keeps the unit price from when it was created.

## Orders

    order create --customer <id> --date <YYYY-MM-DD> --line <sku>:<qty> [--line <sku>:<qty>]...

Prints the new order id. Order ids are `O1`, `O2`, `O3`, ... in creation order.

- At least one `--line` is required (exit 2 without one).
- Each quantity is at least 1. A sku may appear on only one line of an order. The customer and every sku must exist. Anything else is rejected (exit 1).
- If any line asks for more than the product's current stock, the whole order is rejected (exit 1) and no stock changes.
- Otherwise each product's stock goes down by its quantity.
- New orders have status `placed`.

Money:
- line amount = qty × unit price
- subtotal = sum of the line amounts
- tax = subtotal × the customer's tax rate, rounded to the nearest cent, with exact halves rounded up
- total = subtotal + tax

Tax rates by customer country:

| country | rate |
|---|---|
| US | 0% |
| DE | 19% |
| FR | 20% |
| NL | 21% |
| JP | 10% |
| CH | 8.1% |

`order show --id <order-id>` prints these lines, each a tab-separated label and value(s):

    order     <id>
    customer  <customer-id>
    date      <date>
    status    <status>
    line      <sku> <qty> <unit-price> <line-amount>     (one per line, in the order given at creation)
    subtotal  <cents>
    tax       <cents>
    total     <cents>

`order list [--customer <id>]` prints one record per order, in id order (O1, O2, ..., O10, O11): `<id> <customer-id> <date> <status> <total>`. With `--customer`, only that customer's orders; an unknown customer is rejected (exit 1). No orders means no output.

## Examples

(In the examples, `$ ledger` means `java -jar build/app.jar`, and the whitespace between fields is one tab.)

    $ ledger customer add --db d --id C1 --name "Ada Lovelace" --country DE
    C1	Ada Lovelace	DE
    $ ledger product add --db d --sku MUG --name "Coffee mug" --price 1999 --stock 10
    MUG	Coffee mug	1999	10
    $ ledger order create --db d --customer C1 --date 2026-01-05 --line MUG:3
    O1
    $ ledger order show --db d --id O1
    order	O1
    customer	C1
    date	2026-01-05
    status	placed
    line	MUG	3	1999	5997
    subtotal	5997
    tax	1139
    total	7136

Tax: 5997 × 19% = 1139.43, which rounds to 1139.

    $ ledger product show --db d --sku MUG
    MUG	Coffee mug	1999	7
    $ ledger order create --db d --customer C1 --date 2026-01-06 --line MUG:8
    (stderr: not enough stock; exit 1; MUG stays at 7)
    $ ledger customer delete --db d --id C1
    (stderr: customer has orders; exit 1)

A Swiss customer buying 1 item at 5000: tax = 5000 × 8.1% = 405.00, total 5405.
