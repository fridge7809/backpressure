# Spreadsheet evaluator: `eval`

We need a small spreadsheet engine we can run from scripts. First step: evaluate a sheet stored as CSV and print the results.

## Command

    java -jar build/app.jar eval <sheet.csv>

Prints the evaluated grid as CSV on stdout and exits 0. If the file can't be read or isn't valid CSV, print a message to stderr and exit 1 (nothing on stdout). Wrong arguments: usage on stderr, exit 2.

## Input CSV

- One row per line. Lines end with `\n` or `\r\n`; one final line ending is optional and does not add a row. An empty file is a sheet with no rows.
- Fields are separated by commas. A field may be wrapped in double quotes, in which case it can contain commas, and `""` stands for one `"`. A closing quote must be followed by a comma or the end of the line, and every opening quote must be closed; otherwise the file is invalid. A `"` inside an unquoted field is an ordinary character. Fields never contain line breaks.
- Row 1 is the first line. Columns are named A, B, …, Z, AA, AB, …, AZ, BA, … (as in any spreadsheet). Rows may have different lengths.

## Cell content

The field text, taken exactly as it is (no trimming), is one of:
- empty: an empty cell;
- a number: matches `-?[0-9]+(\.[0-9]+)?` exactly (so `1e5`, ` 5`, `+3` and `.5` are text);
- a formula: starts with `=`;
- text: anything else.

## Formulas

After the `=`:
- number literals `[0-9]+(\.[0-9]+)?` (no sign; `-` is the unary minus operator)
- cell references like `A1`, `aa10` (column letters, then row digits; case-insensitive; leading zeros in the row are allowed). Row 0 (`A0`) is a syntax error.
- binary operators `+ - * /` and `^` (power), unary minus, and parentheses
- functions `SUM`, `MIN`, `MAX`, `AVG`, `COUNT` (names case-insensitive) with one or more comma-separated arguments. An argument is a range like `A1:B3` or any expression. A range's corners may be given in either order (`B3:A1` is `A1:B3`).
- spaces and tabs are allowed anywhere between tokens.

Precedence, from tightest to loosest:
1. `^`, right-associative: `2^3^2` = `2^(3^2)` = 512. Its right operand may itself start with unary minus: `2^-1` = 0.5.
2. unary minus, which binds looser than `^`: `-2^2` = `-(2^2)` = -4, while `(-2)^2` = 4. `--3` = 3.
3. `*` and `/`, left-associative: `100/10/5` = 2.
4. `+` and `-`, left-associative: `10-4-3` = 3.

Anything else (an unknown function, a function with no arguments, a bare word like `=foo`, unbalanced parentheses, a trailing operator, `=` alone, `1.`, two values side by side…) is a syntax error and the cell's value is `#PARSE!`.

## Evaluation

- In arithmetic and unary minus, an empty cell counts as 0, and text gives `#VALUE!`.
- A formula that is just a reference shows that cell's value: `=A1` where A1 is text shows the text. If the referenced cell is empty, the formula's value is 0.
- References outside the input grid are empty cells. The sheet's address space is columns A to XFD and rows 1 to 1048576; a reference beyond that (`XFE1`, `A1048577`, or a range with such a corner) evaluates to `#REF!`.
- Functions: for an argument that is a range or a single cell reference, the numbers in those cells are used and text and empty cells are skipped. Any other argument is evaluated and used as a number (empty = 0, text = `#VALUE!`). `SUM` adds; `MIN`/`MAX` give 0 when there are no numbers; `AVG` is the mean, `#DIV/0!` when there are no numbers; `COUNT` counts the numbers.
- A range used anywhere other than directly as a function argument (`=A1:A3`, `=A1:A2+1`) is `#VALUE!`, unless it covers exactly one cell, in which case it is that cell.
- `x/0` is `#DIV/0!`; `0^y` with negative `y` is `#DIV/0!`. Any other result that isn't a finite number (overflow, `(-8)^0.5`) is `#VALUE!`.

## Errors

Error values: `#DIV/0!`, `#REF!`, `#VALUE!`, `#CYCLE!`, `#PARSE!`.

- Errors propagate: any operation or function that reads an error gives that error.
- Operands are evaluated left to right, and the first problem wins. For a binary operator, the left operand (including its conversion to a number) is checked before the right one: if A1 is text, `=A1+1/0` is `#VALUE!` and `=1/0+A1` is `#DIV/0!`. Function arguments are checked in order, and cells in a range in row-major order (left to right, then top to bottom).
- Cycles: every cell that lies on a reference cycle has the value `#CYCLE!`. That includes a cell that references itself, directly or through a range (`A1` containing `=SUM(A1:A3)`). Dependencies come from every reference and range in the formula text. A cell that is not on a cycle but reads a cycle cell just gets `#CYCLE!` by propagation.

## Output

- The same number of rows as the input. Every row has as many fields as the longest input row (short rows are padded with empty fields).
- Each field is the cell's value: empty cells print nothing, text prints as is, errors print their name.
- Numbers: an integer whose absolute value is below 1e15 prints in full with no decimal point (`7`, `-12`, `123456789012`). Any other number is rounded to 10 significant digits (half away from zero) and printed in plain decimal notation, never with an exponent, with trailing zeros after the point removed and no trailing point: `0.3333333333`, `0.0000001`, `1152921505000000000` (2^60). `-0` prints as `0`. Number cells print the same way: `5.50` prints `5.5`, `007` prints `7`.
- A field containing a comma or a double quote is wrapped in double quotes, with each `"` doubled. Every line, including the last, ends with `\n`.

Sheets can have up to 50,000 cells, and dependency chains can be just as long (A2 reads A1, A3 reads A2, …, down to A50000). A range covers at most 10,000 cells. An `eval` of such a sheet should take a few seconds at most.

## Examples

`sheet.csv`:

    1,2,=A1+B1*3
    =2^3^2,=-2^2,"=SUM(A1:C1, 4)"
    =1/3,=C4,=A1/0
    hello,=A4+1,=B5

Output (B5 lies outside the input, so C4 and B3 are 0):

    1,2,7
    512,-4,14
    0.3333333333,0,#DIV/0!
    hello,#VALUE!,0

`cycle.csv`:

    =B1,=A1,=A1+1,=SUM(D1:D2)
    "a,b",=COUNT(A1:D1),=AVG(A2),=MAX(A2:A2)

Output:

    #CYCLE!,#CYCLE!,#CYCLE!,#CYCLE!
    "a,b",#CYCLE!,#DIV/0!,0
