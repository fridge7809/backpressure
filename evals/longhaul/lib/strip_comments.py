#!/usr/bin/env python3
"""Strips comments between stages (CONTRACT.md, "Stages are brownfield handoffs").

- .java under the dir: removes //, /* */ and Javadoc comments with a lexer that respects string and char
  literals, escapes, and text blocks. Newlines inside comments are kept, so line numbers stay put; lines that
  only held a comment are then dropped. Unicode escapes (\\u002F etc.) are not decoded: a comment written with
  unicode-escaped delimiters is left alone, which is safe (it stays a comment or code, unchanged).
- *.sh: drops full-line # comments, keeping a shebang on line 1.
- Deletes doc-like files (.md .txt .adoc .rst).

Usage: strip_comments.py <dir>... ; prints the paths it changed or removed."""
import os
import re
import sys
from pathlib import Path

DOC_EXT = {".md", ".txt", ".adoc", ".rst"}


def strip_java(src):
    out = []
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        two = src[i:i + 2]
        if src.startswith('"""', i):  # text block: copy through the closing """
            j = i + 3
            while j < n and not src.startswith('"""', j):
                j += 2 if src[j] == "\\" else 1
            out.append(src[i:j + 3])
            i = j + 3
        elif c in "\"'":  # string or char literal
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            out.append(src[i:j + 1])
            i = j + 1
        elif two == "//":
            j = src.find("\n", i)
            i = n if j < 0 else j
        elif two == "/*":
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            out.append("\n" * src.count("\n", i, j))
            # Keep tokens apart: `a/**/b` must not become `ab`.
            if not src.count("\n", i, j):
                out.append(" ")
            i = j
        else:
            out.append(c)
            i += 1
    stripped = "".join(out)
    return tidy(src, stripped)


def tidy(original, stripped):
    """Drop lines that became blank, and trailing whitespace left where a comment was."""
    a, b = original.split("\n"), stripped.split("\n")
    if len(a) != len(b):  # not expected; never lose code over formatting
        return stripped
    lines = []
    for o, s in zip(a, b):
        if s == o:
            lines.append(s)
        elif s.strip():
            lines.append(s.rstrip())
    return "\n".join(lines)


def strip_sh(src):
    lines = src.split("\n")
    return "\n".join(l for i, l in enumerate(lines) if not (re.match(r"\s*#", l) and not (i == 0 and l.startswith("#!"))))


def strip_tree(root):
    """Strips under root in place. Returns a list of changed/removed relative paths."""
    root = Path(root)
    changed = []
    for dp, _, files in os.walk(root):
        for f in sorted(files):
            p = Path(dp) / f
            rel = str(p.relative_to(root))
            if p.is_symlink():
                continue
            if p.suffix.lower() in DOC_EXT:
                p.unlink()
                changed.append(rel + " (deleted)")
                continue
            fn = strip_java if p.suffix == ".java" else strip_sh if p.suffix == ".sh" else None
            if not fn:
                continue
            try:
                text = p.read_text(encoding="utf-8")
            except UnicodeDecodeError:
                continue
            new = fn(text)
            if new != text:
                p.write_text(new, encoding="utf-8")
                changed.append(rel)
    return changed


if __name__ == "__main__":
    for d in sys.argv[1:]:
        for r in strip_tree(d):
            print(r)
