#!/bin/sh
# Unit test for lib/strip_comments.py on Nasty.java: no STRIPME text left, string contents intact,
# compiles, and prints the same as the original.
set -u
here=$(cd "$(dirname "$0")" && pwd)
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT
mkdir -p "$t/orig/nasty" "$t/strip/src/nasty"
cp "$here/Nasty.java" "$t/orig/nasty/"; cp "$here/Nasty.java" "$t/strip/src/nasty/"
printf '#!/bin/sh\n# remove me\necho hi # keep trailing\n  # remove indented\n' >"$t/strip/src/x.sh"
printf 'notes\n' >"$t/strip/src/NOTES.md"
python3 "$here/../../lib/strip_comments.py" "$t/strip/src" >/dev/null
f=$t/strip/src/nasty/Nasty.java
rc=0
fail() { echo "  FAIL strip: $1"; rc=1; }
grep -q STRIPME "$f" && fail "comment text left: $(grep -n STRIPME "$f" | head -3)"
for s in 'http://example.com/a//b' '"/\* not a comment \*/"' 'text block // keep' '/\* keep too \*/' "'\\\\''"; do
  grep -q -- "$s" "$f" || fail "lost literal: $s"
done
[ "$(sed -n 1p "$t/strip/src/x.sh")" = '#!/bin/sh' ] || fail "shebang lost"
grep -q 'remove' "$t/strip/src/x.sh" && fail "sh comment left"
grep -q 'keep trailing' "$t/strip/src/x.sh" || fail "sh code line lost"
[ -e "$t/strip/src/NOTES.md" ] && fail "doc file kept"
[ "$(wc -l <"$f")" -lt "$(wc -l <"$here/Nasty.java")" ] || fail "comment-only lines not collapsed"
javac -d "$t/c1" "$t/orig/nasty/Nasty.java" && javac -d "$t/c2" "$f" || fail "does not compile"
[ "$(java -cp "$t/c1" nasty.Nasty)" = "$(java -cp "$t/c2" nasty.Nasty)" ] || fail "behaviour changed"
[ $rc = 0 ] && echo "  ok   stripper: nasty fixture stripped, compiles, same output"
exit $rc
