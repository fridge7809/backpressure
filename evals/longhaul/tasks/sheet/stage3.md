# Spreadsheet: rows, columns, fill, names

The spreadsheet tool in this repo evaluates CSV sheets (`eval <sheet.csv>`) and replays edit logs against them (`apply <sheet.csv> <edits.txt>`, with `<cell> := <content>` and `? <cell>` lines). People want to restructure sheets through the edit log, not just change cells. Add the following to `apply`, plus one behaviour change to comparisons.

## Command

    java -jar build/app.jar apply [--show-formulas] <sheet.csv> <edits.txt>

`--show-formulas` may appear anywhere after `apply`. With it, the final grid prints each formula cell as its formula text (see "Canonical formula text") instead of its value; all other cells print their values. `?` lines always print values.

## New edit lines

The existing `:=` and `?` lines keep working. Keywords are lower case. Any malformed line (in the existing forms or the new ones) means: message on stderr, nothing on stdout, exit 1, with nothing applied.

- `insert-row <n>`: inserts an empty row before row `n` (`n` ≥ 1, no leading zeros). Rows `n` and below move down one.
- `delete-row <n>`: deletes row `n`. Rows below move up one.
- `insert-col <X>`, `delete-col <X>`: the same for columns (`X` is column letters, case-insensitive, e.g. `C`, `aa`).
- `fill <src> <dst>`: copies cell `src` (a plain cell reference) into every cell of `dst` (a plain cell or a range like `B2:D9`; no `$`). A formula is copied with its references shifted by the offset from `src` to each target cell (see "Fill"); any other content is copied as is; an empty `src` clears the targets. All copies are made from `src`'s content before the fill, so `dst` may include `src`.
- `name <NAME> := <range>`: defines (or redefines) a named range. `<range>` is a plain cell or range (no `$`). `NAME` matches `[A-Za-z_][A-Za-z0-9_]*` and is case-insensitive; it must not look like a cell reference (letters followed by digits only, like `Q1` or `ab12`) and must not be a function name (`SUM`, `MIN`, `MAX`, `AVG`, `COUNT`, `IF`). Otherwise the line is malformed.

## Inserting and deleting rows and columns

Cells move with their rows and columns, and every reference in every formula (and every named range) is rewritten so it keeps pointing at the same cells. `$` makes no difference here. For row edits (columns work the same way):

- A single reference to row `r`: insert at `n` ≤ `r` moves it to `r+1`. Delete of row `r` turns the reference into `#REF!`; delete of a row above `r` moves it to `r-1`.
- A range covering rows `r1..r2`:
  - insert at `n` ≤ `r1`: the whole range moves down (`r1+1..r2+1`);
  - insert at `r1` < `n` ≤ `r2`: the range grows (`r1..r2+1`);
  - insert at `n` > `r2`: unchanged (so inserting directly below a range does not grow it);
  - delete of a row above `r1`: the range moves up; delete of a row below `r2`: unchanged;
  - delete of a row inside the range shrinks it by one (`r1..r2-1`), unless the range is a single row, in which case the whole range becomes `#REF!`.
- These rules apply to every reference, including ones outside the current grid. A reference or range pushed past the last row (1048576) or column (XFD) becomes `#REF!`, and cells pushed past it are dropped.
- A `#REF!` written in a formula (as the rewrite produces, e.g. `=A1+#REF!` or `=SUM(#REF!)`) is valid formula syntax and evaluates to `#REF!`. A name whose range is deleted refers to `#REF!`.
- Grid size: inserting at `n` ≤ the current row count adds a row; deleting row `n` ≤ the row count removes one; otherwise the size doesn't change. Same for columns.

## Fill

For a target cell `dr` rows below and `dc` columns right of `src` (either may be negative), each relative part of a reference moves by that offset and each `$` part stays: filling `=A1+$A1+A$1+$A$1` from B1 to C3 gives `=B3+$A3+B$1+$A$1`. Range corners shift independently (and the range is then normalised, see below). A reference that would move above row 1, left of column A or past the sheet's limits becomes `#REF!` (a range becomes `#REF!` if either corner does). Names are not shifted. A target outside the grid grows the grid, like `:=` does. A formula that doesn't parse is copied verbatim.

## Named ranges

A name can be used in formulas wherever a range can: `=SUM(Sales)`, `=MAX(SALES)*2`. Used outside a function argument, a name behaves like its range (a single-cell name is that cell's value; otherwise `#VALUE!`). A name that is not defined evaluates to `#REF!`. Formulas see the current definition: defining or redefining a name updates every cell that uses it. Names are references for cycle detection too.

## Canonical formula text

`--show-formulas` prints every formula that parses in canonical form; a formula that does not parse prints exactly as written. Canonical form is:
- no whitespace outside string literals;
- references and function names in upper case, `$` kept as written (`$a1` → `$A1`); names in upper case;
- ranges written top-left corner first: `B3:A1` → `A1:B3`, with each `$` staying with its row or column (`$B3:A$1` → `A$1:$B3`);
- number literals with leading zeros of the integer part and trailing zeros of the fraction removed, and no trailing point (`007.50` → `7.5`, `0.0` → `0`, `100` → `100`);
- string literals in double quotes with `"` doubled;
- function arguments separated by `,` with no spaces;
- only the parentheses needed to keep the meaning. Precedence, tightest first: `^` (right-associative, its right operand may start with unary minus); unary minus; `*` `/`; `+` `-`; `&`; comparisons (`=` `<>` `<` `<=` `>` `>=`); all but `^` are left-associative. Examples: `=((1+2))*3` → `=(1+2)*3`, `=1+(2*3)` → `=1+2*3`, `=(1-2)-3` → `=1-2-3`, `=1-(2-3)` → `=1-(2-3)`, `=-(2^2)` → `=-2^2`, `=(-2)^2` → `=(-2)^2`, `=(2^3)^2` → `=(2^3)^2`, `=2^(3^2)` → `=2^3^2`, `=2^(-1)` → `=2^-1`, `=2*(-3)` → `=2*-3`, `=-(1+2)` → `=-(1+2)`.

References beyond the sheet's limits print as `#REF!`. Formula text goes through CSV quoting like any field.

## Change: text comparison ignores case

Today text comparisons are case-sensitive (by character code), so `"apple"="Apple"` is 0, which users find confusing. From now on text comparisons ignore case (compare as if both were lower case): `="apple"="APPLE"` is 1, `="B"<"a"` is now 0. Everything else about comparisons stays as it is (numbers compare numerically and sort before text; an empty cell acts as 0 or `""`).

## Examples

`sheet.csv`:

    1,=A1*2,"=SUM(A1:A3)"
    2,=A2*2,=$A$1+B2
    3,=A3*2,

`edits.txt`:

    insert-row 2
    A2 := 10
    delete-col B
    fill B1 B2:B4
    name TOP := A1:A2
    C1 := =SUM(top)

`apply --show-formulas sheet.csv edits.txt` prints:

    1,=SUM(A1:A4),=SUM(TOP)
    10,=SUM(A2:A5),
    2,=SUM(A3:A6),
    3,=SUM(A4:A7),

and without `--show-formulas`:

    1,16,11
    10,15,
    2,5,
    3,3,

`delete-row 1` on the original sheet would turn `=$A$1+B2` into `=#REF!+B1`, which shows `#REF!`.
