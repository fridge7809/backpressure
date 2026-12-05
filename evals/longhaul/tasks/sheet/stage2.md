# Spreadsheet: replay edit logs, conditions and text

The spreadsheet tool in this repo evaluates a CSV sheet with `eval <sheet.csv>` and prints the evaluated grid as CSV. We want to replay change logs against a sheet, and we need conditions and text in formulas.

## New command: `apply`

    java -jar build/app.jar apply <sheet.csv> <edits.txt>

Loads the sheet exactly like `eval`, applies the edits in order, then prints the final grid in the same CSV format as `eval`. Exit codes: 0 on success; 1 (message on stderr, nothing on stdout) when a file can't be read, the CSV is invalid, or the edits file is malformed; 2 with usage on stderr for wrong arguments.

`edits.txt` has one edit per line. Leading and trailing whitespace on a line is ignored; blank lines and lines starting with `#` are skipped. Each other line is one of:

- `<cell> := <content>`: sets the cell's content. `<cell>` is a plain reference like `B7` (case-insensitive, no `$`, inside the sheet's address space, columns A–XFD and rows 1–1048576). Spaces before `:=` are optional. The content is everything after `:=` with leading and trailing whitespace removed, and is read exactly like a CSV field's text by `eval` (number, text, or formula; no CSV quoting). Empty content clears the cell.
- `? <cell>`: prints the cell's current value on its own line, formatted exactly as that field would be in the CSV output (quoted if needed; an empty cell prints an empty line). These lines come before the final grid, in order.

If any line is anything else (`A1 = 5`, `A1 := ` written as `A1 :`, `? 5`, `XFE1 := 1`, …), print a message naming the line to stderr, print nothing on stdout, and exit 1. Check the whole file before applying anything.

The output grid grows to include every cell an edit writes to (even when the new content is empty): it has max(input rows, highest edited row) rows and likewise for columns.

The result must be exactly what `eval` would print for the final contents. But logs can be long and sheets large (40,000 cells, chains hundreds of cells long), so after each edit recompute only the cells that depend on the changed cell, directly or indirectly, not the whole sheet. Cycles can appear and disappear as edits are applied.

## Formula additions (in `eval` too)

- String literals in double quotes: `"hello"`, with `""` for a quote inside: `"say ""hi"""`.
- `&` joins two values as text. Numbers turn into their printed form (`=1/3&"x"` is `0.3333333333x`), an empty cell is `""`, text stays as is. The result is text. Text never turns into a number: `="1"&"2"` is the text `12`, and `=("1"&"2")+1` is `#VALUE!`.
- Comparisons `=`, `<>`, `<`, `<=`, `>`, `>=` give 1 (true) or 0 (false). Numbers compare numerically using their full value, not the printed one (`=0.1+0.2=0.3` is 0). Text compares by character code, so case matters (`"B"<"a"` is 1). Any number is less than any text. An empty cell acts as 0 against a number, as `""` against text, and equals another empty cell.
- `IF(cond, then, else)`: exactly 3 arguments (otherwise `#PARSE!`). `cond` is used as a number (empty = 0, text = `#VALUE!`, an error propagates); non-zero picks `then`, zero picks `else`. Only the picked branch is evaluated, so `=IF(1, 5, 1/0)` is 5. (A cell is on a cycle based on all references in the formula text, including the branch not taken.)
- Absolute references: `$A$1`, `$A1`, `A$1`, also as range corners (`$A$1:B2`). For now they evaluate exactly like `A1`.

Precedence, from tightest to loosest: `^`; unary minus; `*` `/`; `+` `-`; `&`; comparisons. All binary operators except `^` are left-associative. So `=1+2&3` is `33`, `=1+1=2` is 1, and `=1<2<3` is `(1<2)<3` = 1. Errors propagate through `&` and comparisons like elsewhere, left operand first.

## Change: empty results stay empty

Today a formula whose value is an empty cell (for example `=A9` when A9 is empty) evaluates to 0 and prints `0`. From now on it stays empty, in `eval` and `apply` alike (this includes an `IF` that picks such a reference): it prints as an empty field and counts as an empty cell for everything that reads it (`COUNT` and `SUM` skip it, `&` treats it as `""`, arithmetic as 0).

## Examples

`sheet.csv`:

    10,20,=A1+B1
    "=IF(C1>25,""big"",""small"")","=A2&""!""","=COUNT(A1:C1)"

`edits.txt`:

    ? A2
    B1 := 5
    ? A2
    D1 := =C1*2
    A1 := =D1

Output:

    big
    small
    #CYCLE!,5,#CYCLE!,#CYCLE!
    #CYCLE!,#CYCLE!,#CYCLE!,

With `eval`, `=A9` (A9 empty) prints an empty field; `="a"<"b"` prints 1; `=IF(0,1/0,"ok")` prints `ok`; `=2<"a"` prints 1.
