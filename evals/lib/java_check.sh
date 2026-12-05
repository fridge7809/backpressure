#!/bin/sh
# Compiles src/main/java of the current repo and runs a hidden check program against it.
# Usage: java_check.sh <Check.java>. Exit 0 when it compiles and the check passes.
set -u
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
find src/main/java -name '*.java' > "$out/sources"
javac -d "$out/classes" @"$out/sources" || { echo "compile failed"; exit 1; }
java -cp "$out/classes" "$1"
