#!/bin/sh
# Generates the large graphs into oracle/data/ on first use. Idempotent: a no-op once they exist.
set -e
here=$(cd "$(dirname "$0")" && pwd)
data=$here/../data
[ -s "$data/large.csv" ] && [ -s "$data/large-legacy.csv" ] && exit 0
java "$here/Gen.java" "$data"
