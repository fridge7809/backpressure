#!/usr/bin/env python3
"""Writes the large perf inputs into the data dir given as argv[1]. Deterministic; skips files that exist.

Files are written to a temp name and renamed, so concurrent runs are safe.
"""
import os
import sys


class Lcg:
    """A fixed 64-bit LCG, so output never depends on the Python version."""

    def __init__(self, seed):
        self.state = seed

    def next(self, bound):
        self.state = (self.state * 6364136223846793005 + 1442695040888963407) % (1 << 64)
        return (self.state >> 33) % bound


def col(c):
    name = ""
    while c > 0:
        c, r = divmod(c - 1, 26)
        name = chr(65 + r) + name
    return name


def chain():
    """One column, 50,000 rows: A1=1 and each cell adds 1 to the one above."""
    yield "1\n"
    for r in range(2, 50_001):
        yield f"=A{r - 1}+1\n"


def grid():
    """400 rows x 100 columns of mixed formulas reading the row above and the cell to the left."""
    g = Lcg(1)
    yield ",".join(str(g.next(100)) for _ in range(100)) + "\n"
    for r in range(2, 401):
        cells = []
        for c in range(1, 101):
            up, left = f"{col(c)}{r - 1}", f"{col(c - 1)}{r}" if c > 1 else None
            k = g.next(10)
            if r > 100 and r % 100 == 1:
                cells.append(f'"=SUM({col(c)}{r - 100}:{col(c)}{r - 1})/100"')
            elif k < 4 or left is None:
                cells.append(f"={up}+{g.next(5)}")
            elif k < 6:
                cells.append(f'"=MAX({up},{left})-1"')
            elif k < 8:
                cells.append(f"=({up}*3+{left})/4")
            elif k < 9:
                cells.append(f"={up}-{left}/2")
            else:
                cells.append(str(g.next(1000)))
        yield ",".join(cells) + "\n"


def chains():
    """400 rows x 100 columns: each column is a chain counting up; row 401 sums each column."""
    g = Lcg(2)
    yield ",".join(str(g.next(100)) for _ in range(100)) + "\n"
    for r in range(2, 401):
        yield ",".join(f"={col(c)}{r - 1}+1" for c in range(1, 101)) + "\n"
    yield ",".join(f'"=SUM({col(c)}1:{col(c)}400)"' for c in range(1, 101)) + "\n"


def content_edit(g):
    r, c = 1 + g.next(400), 1 + g.next(100)
    k = g.next(100)
    if k < 40 or r == 1:
        content = str(g.next(1000))
    elif k < 70:
        content = f"={col(c)}{r - 1}+{g.next(9)}"
    elif k < 95:
        content = f"={col(c)}{r - 1}-{g.next(9)}"
    elif k < 98:
        content = f"={col(c)}{min(400, r + 1 + g.next(50))}+1"
    else:
        content = ""
    return f"{col(c)}{r} := {content}\n"


def query(g):
    return f"? {col(1 + g.next(100))}{1 + g.next(401)}\n"


def edits2():
    """120 content edits (some create or break cycles), with a query after every 2nd."""
    g = Lcg(3)
    for i in range(1, 121):
        yield content_edit(g)
        if i % 2 == 0:
            yield query(g)


def edits3():
    """150 content edits, 8 row/column insertions and deletions, fills, names, and queries."""
    g = Lcg(4)
    yield "name TOP := A1:CV1\n"
    for i in range(1, 161):
        if i % 20 == 0:
            op = ["insert-row", "delete-row", "insert-col", "delete-col"][g.next(4)]
            yield f"{op} {1 + g.next(300)}\n" if op.endswith("row") else f"{op} {col(1 + g.next(90))}\n"
        elif i % 60 == 7:
            c = 1 + g.next(90)
            yield f"fill {col(c)}{2 + g.next(200)} {col(c)}{220 + g.next(20)}:{col(c + 5)}{240 + g.next(20)}\n"
        elif i % 40 == 3:
            yield f"{col(1 + g.next(100))}{1 + g.next(400)} := =SUM(TOP)+COUNT(TOP)\n"
        else:
            yield content_edit(g)
        if i % 4 == 0:
            yield query(g)


FILES = {
    "chain.csv": chain,
    "grid.csv": grid,
    "chains.csv": chains,
    "edits2.txt": edits2,
    "edits3.txt": edits3,
}


def main():
    data = sys.argv[1]
    os.makedirs(data, exist_ok=True)
    for name, make in FILES.items():
        path = os.path.join(data, name)
        if os.path.exists(path):
            continue
        tmp = f"{path}.{os.getpid()}.tmp"
        with open(tmp, "w", newline="\n") as f:
            f.writelines(make())
        os.replace(tmp, path)


if __name__ == "__main__":
    main()
