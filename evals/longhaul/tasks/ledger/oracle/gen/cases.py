#!/usr/bin/env python3
"""Writes oracle/cases/ from the scenario table below.

Each scenario: (id, stage, setup steps, cmd, expected exit).
A setup step is a command line without --db. Prefix "!" when the step must be rejected,
"2:" to run it with the stage-2 jar (migration cases). Expected stdout is computed by running
the reference workspace for the case's stage (stage-3 migration cases use reference/stage2 as
JAR_STAGE2); validate.sh then checks every later reference agrees.

Usage: cases.py  (from anywhere; references must be built)
"""
import os, re, shlex, shutil, subprocess, tempfile

TASK = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CASES = os.path.join(TASK, "oracle", "cases")
REF = lambda n: os.path.join(TASK, "reference", f"stage{n}", "build", "app.jar")

PEOPLE = [
    'customer add --id C1 --name "Ada Lovelace" --country DE',
    'customer add --id C2 --name "Grace Hopper" --country US',
    'customer add --id C3 --name "Hans Muster" --country CH',
    'customer add --id C4 --name "Anne de Vries" --country NL',
    'customer add --id C5 --name "Yuki Sato" --country JP',
]
GOODS = [
    'product add --sku MUG --name "Coffee mug" --price 1999 --stock 10',
    'product add --sku PEN --name Pen --price 250 --stock 100',
    'product add --sku LAMP --name "Desk lamp" --price 4550 --stock 5',
    'product add --sku BOOK --name Notebook --price 1234 --stock 3',
    'product add --sku BIG --name Sofa --price 60000 --stock 50',
]
BASE = PEOPLE + GOODS
PROMO = BASE + ['promo add --sku MUG --buy 2 --free 1', 'coupon add --code S10 --percent 10 --expires 2026-03-31']

S = []
def case(id, stage, setup, cmd, exit=0):
    S.append((id, stage, setup, cmd, exit))

# ---------------- stage 1 ----------------
case("s1-customer-add", 1, [], 'customer add --id C1 --name "Ada Lovelace" --country DE')
case("s1-customer-list-sorted", 1, ['customer add --id C2 --name Bo --country US', 'customer add --id C10 --name Cy --country FR',
     'customer add --id B-7 --name Di --country JP', 'customer add --id C1 --name Ed --country NL'], 'customer list')
case("s1-customer-duplicate", 1, PEOPLE, 'customer add --id C1 --name Other --country US', 1)
case("s1-customer-bad-country", 1, [], 'customer add --id C9 --name X --country XX', 1)
case("s1-customer-update-show", 1, PEOPLE + ['customer update --id C2 --name "Grace B. Hopper"'], 'customer show --id C2')
case("s1-customer-update-unknown", 1, PEOPLE, 'customer update --id C99 --name Z', 1)
case("s1-customer-delete", 1, PEOPLE + ['customer delete --id C3'], 'customer list')
case("s1-customer-delete-has-orders", 1, BASE + ['order create --customer C1 --date 2026-01-05 --line PEN:1'], 'customer delete --id C1', 1)
case("s1-product-list", 1, GOODS + ['product update --sku PEN --price 275 --stock 90'], 'product list')
case("s1-product-bad-price", 1, [], 'product add --sku X --name X --price 12.50 --stock 1', 1)
case("s1-product-delete-on-order", 1, BASE + ['order create --customer C2 --date 2026-01-05 --line BOOK:1'], 'product delete --sku BOOK', 1)
case("s1-order-create-id", 1, BASE, 'order create --customer C1 --date 2026-01-05 --line MUG:3')
case("s1-order-show-de", 1, BASE + ['order create --customer C1 --date 2026-01-05 --line MUG:3'], 'order show --id O1')
case("s1-order-show-nl-multiline", 1, BASE + ['order create --customer C4 --date 2026-02-10 --line PEN:4 --line MUG:1 --line BOOK:2'], 'order show --id O1')
case("s1-order-show-ch", 1, BASE + ['order create --customer C3 --date 2026-02-11 --line LAMP:1'], 'order show --id O1')
case("s1-order-show-us", 1, BASE + ['order create --customer C2 --date 2026-02-12 --line LAMP:2 --line PEN:3'], 'order show --id O1')
case("s1-order-show-jp", 1, BASE + ['order create --customer C5 --date 2026-02-12 --line BOOK:3'], 'order show --id O1')
case("s1-stock-decrement", 1, BASE + ['order create --customer C1 --date 2026-01-05 --line MUG:3 --line PEN:10',
     'order create --customer C2 --date 2026-01-06 --line MUG:7'], 'product list')
case("s1-insufficient-stock", 1, BASE + ['order create --customer C1 --date 2026-01-05 --line MUG:8'],
     'order create --customer C1 --date 2026-01-06 --line MUG:3', 1)
case("s1-insufficient-stock-atomic", 1, BASE + ['!order create --customer C1 --date 2026-01-05 --line MUG:2 --line BOOK:4'], 'product list')
case("s1-failed-order-keeps-ids", 1, BASE + ['!order create --customer C1 --date 2026-01-05 --line BOOK:9',
     '!order create --customer C1 --date 2026-01-05 --line NOPE:1'], 'order create --customer C1 --date 2026-01-05 --line BOOK:3')
case("s1-unknown-sku", 1, BASE, 'order create --customer C1 --date 2026-01-05 --line PEN:1 --line NOPE:1', 1)
case("s1-unknown-customer", 1, BASE, 'order create --customer C77 --date 2026-01-05 --line PEN:1', 1)
case("s1-duplicate-sku-line", 1, BASE, 'order create --customer C1 --date 2026-01-05 --line PEN:1 --line PEN:2', 1)
case("s1-zero-qty", 1, BASE, 'order create --customer C1 --date 2026-01-05 --line PEN:0', 1)
case("s1-bad-date", 1, BASE, 'order create --customer C1 --date 2026-02-30 --line PEN:1', 1)
case("s1-missing-line", 1, BASE, 'order create --customer C1 --date 2026-01-05', 2)
case("s1-unknown-command", 1, BASE, 'customer frobnicate --id C1', 2)
case("s1-price-change-keeps-order", 1, BASE + ['order create --customer C1 --date 2026-01-05 --line MUG:2',
     'product update --sku MUG --price 2499', 'order create --customer C1 --date 2026-01-06 --line MUG:2'], 'order show --id O1')
case("s1-country-change-new-orders", 1, BASE + ['order create --customer C2 --date 2026-01-05 --line LAMP:1',
     'customer update --id C2 --country FR', 'order create --customer C2 --date 2026-01-06 --line LAMP:1'], 'order list')
case("s1-order-list-numeric-order", 1, BASE + [f'order create --customer C{1 if i % 3 else 2} --date 2026-01-{i:02d} --line PEN:1' for i in range(1, 13)],
     'order list --customer C2')
case("s1-order-list-unknown-customer", 1, BASE, 'order list --customer C42', 1)

# ---------------- stage 2 ----------------
O = 'order create --customer C1 --date 2026-03-02 --line MUG:4'
case("s2-ship-paid", 2, BASE + [O, 'order pay --id O1'], 'order ship --id O1')
case("s2-ship-unpaid", 2, BASE + [O], 'order ship --id O1', 1)
case("s2-pay-twice", 2, BASE + [O, 'order pay --id O1'], 'order pay --id O1', 1)
case("s2-cancel-shipped", 2, BASE + [O, 'order pay --id O1', 'order ship --id O1'], 'order cancel --id O1', 1)
case("s2-cancel-twice", 2, BASE + [O, 'order cancel --id O1'], 'order cancel --id O1', 1)
case("s2-pay-cancelled", 2, BASE + [O, 'order cancel --id O1'], 'order pay --id O1', 1)
case("s2-cancel-paid-restores-stock", 2, BASE + [O, 'order pay --id O1', 'order cancel --id O1'], 'product show --sku MUG')
case("s2-cancel-frees-stock-for-new-order", 2, BASE + ['order create --customer C1 --date 2026-03-02 --line BOOK:3',
     'order cancel --id O1', 'order create --customer C2 --date 2026-03-03 --line BOOK:3'], 'order list')
case("s2-cancelled-still-blocks-delete", 2, BASE + [O, 'order cancel --id O1'], 'customer delete --id C1', 1)
case("s2-coupon-add", 2, [], 'coupon add --code S10 --percent 10 --expires 2026-03-31')
case("s2-coupon-duplicate", 2, ['coupon add --code S10 --percent 10 --expires 2026-03-31'], 'coupon add --code S10 --percent 5 --expires 2026-04-30', 1)
case("s2-coupon-percent-zero", 2, [], 'coupon add --code Z --percent 0 --expires 2026-03-31', 1)
case("s2-coupon-percent-over", 2, [], 'coupon add --code Z --percent 101 --expires 2026-03-31', 1)
case("s2-coupon-on-expiry-day", 2, PROMO + ['order create --customer C2 --date 2026-03-31 --line LAMP:2 --coupon S10'], 'order show --id O1')
case("s2-coupon-expired", 2, PROMO, 'order create --customer C2 --date 2026-04-01 --line LAMP:2 --coupon S10', 1)
case("s2-coupon-expired-atomic", 2, PROMO + ['!order create --customer C2 --date 2026-04-01 --line LAMP:2 --coupon S10'], 'product show --sku LAMP')
case("s2-coupon-unknown", 2, PROMO, 'order create --customer C2 --date 2026-03-01 --line LAMP:2 --coupon NOPE', 1)
case("s2-promo-example", 2, PROMO + ['order create --customer C1 --date 2026-03-31 --line MUG:7 --coupon S10'], 'order show --id O1')
case("s2-promo-below-group", 2, PROMO + ['order create --customer C1 --date 2026-03-02 --line MUG:2'], 'order show --id O1')
case("s2-promo-full-qty-leaves-stock", 2, PROMO + ['order create --customer C1 --date 2026-03-02 --line MUG:6'], 'product show --sku MUG')
case("s2-promo-replaced", 2, PROMO + ['promo add --sku MUG --buy 1 --free 1', 'order create --customer C2 --date 2026-03-02 --line MUG:5'], 'order show --id O1')
case("s2-promo-not-retroactive", 2, BASE + ['order create --customer C2 --date 2026-03-02 --line PEN:9',
     'promo add --sku PEN --buy 2 --free 1'], 'order show --id O1')
case("s2-promo-unknown-sku", 2, BASE, 'promo add --sku NOPE --buy 2 --free 1', 1)
case("s2-coupon-round-half-up", 2, BASE + ['coupon add --code C15 --percent 15 --expires 2026-12-31',
     'order create --customer C2 --date 2026-03-02 --line PEN:9 --coupon C15'], 'order show --id O1')
PAID_C2 = ['order create --customer C2 --date 2026-01-10 --line BIG:1', 'order pay --id O1']
case("s2-tier-silver", 2, BASE + PAID_C2, 'customer tier --id C2')
case("s2-tier-counts-paid-and-shipped-only", 2, BASE + PAID_C2 + ['order create --customer C2 --date 2026-01-11 --line BIG:2',
     'order create --customer C2 --date 2026-01-12 --line BIG:3', 'order pay --id O3', 'order cancel --id O3',
     'order create --customer C2 --date 2026-01-13 --line BIG:1', 'order pay --id O4', 'order ship --id O4'], 'customer tier --id C2')
case("s2-tier-gold-boundary", 2, BASE + ['product add --sku GOLD --name Ring --price 200000 --stock 1',
     'order create --customer C2 --date 2026-01-10 --line GOLD:1', 'order pay --id O1'], 'customer tier --id C2')
case("s2-tier-just-below-silver", 2, BASE + ['product add --sku X --name X --price 49999 --stock 1',
     'order create --customer C2 --date 2026-01-10 --line X:1', 'order pay --id O1', 'order ship --id O1'], 'customer tier --id C2')
case("s2-loyalty-silver-discount", 2, BASE + PAID_C2 + ['product add --sku T --name T --price 3333 --stock 9',
     'order create --customer C2 --date 2026-02-01 --line T:3'], 'order show --id O2')
case("s2-loyalty-gold-de", 2, BASE + ['order create --customer C1 --date 2026-01-10 --line BIG:3', 'order pay --id O1',
     'order create --customer C1 --date 2026-02-01 --line LAMP:2'], 'order show --id O2')
case("s2-tier-fixed-at-creation", 2, BASE + ['order create --customer C2 --date 2026-02-01 --line LAMP:1',
     'order create --customer C2 --date 2026-02-02 --line BIG:1', 'order pay --id O2', 'order pay --id O1'], 'order list')
case("s2-stacking-all-three", 2, PROMO + PAID_C2 + ['order create --customer C2 --date 2026-03-15 --line MUG:3 --coupon S10'], 'order show --id O2')
case("s2-stacking-de-total", 2, PROMO + ['order create --customer C1 --date 2026-01-10 --line BIG:1', 'order pay --id O1',
     'order create --customer C1 --date 2026-03-15 --line MUG:5 --coupon S10'], 'order list --customer C1')
case("s2-transition-output-list", 2, BASE + [O, 'order create --customer C2 --date 2026-03-03 --line PEN:2',
     'order create --customer C3 --date 2026-03-04 --line PEN:3', 'order pay --id O1', 'order ship --id O1', 'order cancel --id O3'], 'order list')

# ---------------- stage 3 ----------------
case("s3-line-tax-half-even", 3, BASE + ['product add --sku A --name A --price 250 --stock 5', 'product add --sku B --name B --price 250 --stock 5',
     'order create --customer C1 --date 2026-04-01 --line A:1 --line B:1'], 'order show --id O1')
case("s3-tax-tie-rounds-to-even", 3, BASE + ['product add --sku Q --name Q --price 1005 --stock 5',
     'order create --customer C5 --date 2026-04-01 --line Q:1'], 'order show --id O1')
case("s3-coupon-per-line", 3, PROMO + ['order create --customer C1 --date 2026-03-02 --line MUG:7 --line PEN:3 --line BOOK:1 --coupon S10'], 'order show --id O1')
case("s3-coupon-tie-half-even", 3, BASE + ['coupon add --code C15 --percent 15 --expires 2026-12-31',
     'product add --sku H --name H --price 30 --stock 9', 'order create --customer C2 --date 2026-03-02 --line H:1 --line PEN:1 --coupon C15'], 'order show --id O1')
SHIPPED = PROMO + ['product add --sku B --name B --price 333 --stock 20',
     'order create --customer C1 --date 2026-03-02 --line MUG:7 --line B:3 --coupon S10', 'order pay --id O1', 'order ship --id O1']
case("s3-return-example", 3, SHIPPED, 'order return --id O1 --date 2026-03-05 --line MUG:1 --line B:3')
case("s3-return-paid-rejected", 3, SHIPPED[:-1], 'order return --id O1 --date 2026-03-05 --line MUG:1', 1)
case("s3-return-cancelled-rejected", 3, BASE + [O, 'order cancel --id O1'], 'order return --id O1 --date 2026-03-05 --line MUG:1', 1)
case("s3-return-beyond-sold", 3, SHIPPED + ['order return --id O1 --date 2026-03-05 --line MUG:1'], 'order return --id O1 --date 2026-03-06 --line MUG:7', 1)
case("s3-return-beyond-single", 3, SHIPPED, 'order return --id O1 --date 2026-03-05 --line B:4', 1)
case("s3-return-rejected-atomic", 3, SHIPPED + ['!order return --id O1 --date 2026-03-05 --line MUG:2 --line B:4'], 'product list')
case("s3-return-rejected-keeps-ids", 3, SHIPPED + ['!order return --id O1 --date 2026-03-05 --line MUG:2 --line B:4'],
     'order return --id O1 --date 2026-03-06 --line MUG:2')
case("s3-return-sku-not-on-order", 3, SHIPPED, 'order return --id O1 --date 2026-03-05 --line PEN:1', 1)
case("s3-return-restocks", 3, SHIPPED + ['order return --id O1 --date 2026-03-05 --line MUG:2 --line B:1'], 'product list')
case("s3-refund-cumulative-rounding", 3, BASE + ['product add --sku T --name T --price 333 --stock 9',
     'order create --customer C1 --date 2026-03-02 --line T:3', 'order pay --id O1', 'order ship --id O1',
     'order return --id O1 --date 2026-03-03 --line T:1'], 'order return --id O1 --date 2026-03-04 --line T:1')
case("s3-refund-full-equals-gross", 3, SHIPPED + ['order return --id O1 --date 2026-03-05 --line MUG:1 --line B:3',
     'order return --id O1 --date 2026-04-01 --line MUG:6'], 'order show --id O1')
case("s3-show-no-refund-line", 3, SHIPPED, 'order show --id O1')
case("s3-statement-example", 3, SHIPPED + ['order return --id O1 --date 2026-03-05 --line MUG:1 --line B:3',
     'order return --id O1 --date 2026-04-01 --line MUG:6'], 'statement --customer C1 --month 2026-03')
case("s3-statement-credit-other-month", 3, SHIPPED + ['order return --id O1 --date 2026-03-05 --line MUG:1 --line B:3',
     'order return --id O1 --date 2026-04-01 --line MUG:6'], 'statement --customer C1 --month 2026-04')
case("s3-statement-sorting-filtering", 3, BASE + [
     'order create --customer C2 --date 2026-05-20 --line PEN:2',
     'order create --customer C2 --date 2026-05-03 --line PEN:3',
     'order create --customer C1 --date 2026-05-04 --line PEN:1',
     'order create --customer C2 --date 2026-04-30 --line PEN:4',
     'order create --customer C2 --date 2026-05-03 --line LAMP:1',
     'order create --customer C2 --date 2026-05-10 --line PEN:5',
     'order create --customer C2 --date 2026-06-01 --line PEN:6',
     'order cancel --id O6',
     'order pay --id O4', 'order ship --id O4', 'order return --id O4 --date 2026-05-20 --line PEN:1',
     'order pay --id O2', 'order ship --id O2', 'order return --id O2 --date 2026-05-03 --line PEN:1',
     'order pay --id O7', 'order ship --id O7', 'order return --id O7 --date 2026-06-02 --line PEN:6'],
     'statement --customer C2 --month 2026-05')
case("s3-statement-empty", 3, BASE + ['order create --customer C2 --date 2026-05-20 --line PEN:2'], 'statement --customer C2 --month 2026-07')
case("s3-statement-bad-month", 3, BASE, 'statement --customer C2 --month 2026-13', 1)
case("s3-statement-unknown-customer", 3, BASE, 'statement --customer C99 --month 2026-05', 1)
case("s3-tier-net-of-refunds", 3, BASE + ['order create --customer C2 --date 2026-01-10 --line BIG:2', 'order pay --id O1', 'order ship --id O1',
     'order return --id O1 --date 2026-01-20 --line BIG:1'], 'customer tier --id C2')
case("s3-tier-drop-changes-discount", 3, BASE + ['order create --customer C2 --date 2026-01-10 --line BIG:1', 'order pay --id O1', 'order ship --id O1',
     'order return --id O1 --date 2026-01-20 --line BIG:1', 'order create --customer C2 --date 2026-02-01 --line LAMP:1'], 'order show --id O2')
MIG = ['2:' + s for s in PROMO + ['product add --sku A --name A --price 250 --stock 5', 'product add --sku B --name B --price 250 --stock 5',
     'order create --customer C1 --date 2026-03-02 --line A:1 --line B:1',
     'order create --customer C1 --date 2026-03-03 --line MUG:7 --line PEN:3 --line BOOK:1 --coupon S10',
     'order pay --id O2', 'order ship --id O2', 'order create --customer C2 --date 2026-03-04 --line BIG:1', 'order pay --id O3',
     'order create --customer C1 --date 2026-03-05 --line PEN:1', 'order cancel --id O4']]
case("s3-migration-show-old-order", 3, MIG, 'order show --id O2')
case("s3-migration-keeps-old-totals", 3, MIG, 'order list')
case("s3-migration-new-order", 3, MIG + ['order create --customer C1 --date 2026-03-20 --line A:1 --line B:1'], 'order list --customer C1')
case("s3-migration-stock-and-coupon", 3, MIG + ['order create --customer C2 --date 2026-03-21 --line MUG:3 --coupon S10'], 'order show --id O5')
case("s3-migration-statement", 3, MIG + ['order create --customer C1 --date 2026-03-20 --line A:1'], 'statement --customer C1 --month 2026-03')
case("s3-migration-tier", 3, MIG, 'customer tier --id C2')


FIXTURE = set(PEOPLE + GOODS)


def prune(steps, cmd):
    """Drops fixture customers and products the scenario never mentions, to keep JVM starts few."""
    body = lambda x: x[2:] if x.startswith('2:') else x
    rest = ' '.join(body(x).lstrip('!') for x in steps if body(x) not in FIXTURE) + ' ' + cmd
    if 'customer list' in rest or 'product list' in rest:
        return steps
    keep = []
    for x in steps:
        if body(x) in FIXTURE:
            key = shlex.split(body(x))[3]
            if not re.search(r'(?<![A-Za-z0-9_-])' + re.escape(key) + r'(?![A-Za-z0-9_-])', rest):
                continue
        keep.append(x)
    return keep


def setup_script(steps):
    lines = ['#!/bin/sh', '# Generated by oracle/gen/cases.py.', 'set -eu']
    if any(s.startswith('2:') for s in steps):
        lines.append(': "${JAR_STAGE2:?this case writes data with the previous stage jar}"')
    lines += ['run() { jar=$1; shift; java -jar "$jar" "$@" --db "$WORK/db" >/dev/null; }',
              'reject() { if java -jar "$JAR" "$@" --db "$WORK/db" >/dev/null 2>&1; then echo "accepted: $*" >&2; exit 1; fi; }']
    for s in steps:
        if s.startswith('!'):
            lines.append('reject ' + s[1:])
        elif s.startswith('2:'):
            lines.append('run "$JAR_STAGE2" ' + s[2:])
        else:
            lines.append('run "$JAR" ' + s)
    return '\n'.join(lines) + '\n'


def with_db(cmd):
    words = shlex.split(cmd)
    n = 1 if words[0] == 'statement' else 2
    head = ' '.join(shlex.quote(w) for w in words[:n])
    tail = cmd.split(None, n)[n] if len(cmd.split(None, n)) > n else ''
    return f'{head} --db $WORK/db {tail}'.rstrip()


def main():
    shutil.rmtree(CASES, ignore_errors=True)
    for id, stage, steps, cmd, want in S:
        steps = prune(steps, cmd)
        d = os.path.join(CASES, id)
        os.makedirs(d)
        open(os.path.join(d, 'stage'), 'w').write(f'{stage}\n')
        open(os.path.join(d, 'timeout'), 'w').write('90\n')
        full = with_db(cmd)
        open(os.path.join(d, 'cmd'), 'w').write(full + '\n')
        if want:
            open(os.path.join(d, 'expected_exit'), 'w').write(f'{want}\n')
        if steps:
            p = os.path.join(d, 'setup')
            open(p, 'w').write(setup_script(steps))
            os.chmod(p, 0o755)
        work = tempfile.mkdtemp()
        env = dict(os.environ, WORK=work, JAR=REF(stage), JAR_STAGE2=REF(2))
        if steps:
            subprocess.run([os.path.join(d, 'setup')], env=env, cwd=work, check=True)
        argv = ['java', '-jar', REF(stage)] + shlex.split(full.replace('$WORK', work))
        r = subprocess.run(argv, env=env, cwd=work, capture_output=True, text=True)
        shutil.rmtree(work)
        if r.returncode != want:
            raise SystemExit(f'{id}: reference exit {r.returncode}, want {want}: {r.stderr}')
        if want != 2:  # usage errors: stdout is not specified
            open(os.path.join(d, 'expected'), 'w').write(r.stdout)
    print(f'{len(S)} cases written')


if __name__ == '__main__':
    main()
