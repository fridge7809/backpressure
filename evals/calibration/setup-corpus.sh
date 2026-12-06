#!/bin/sh
# Clones the calibration corpus (apache/commons-lang at a pinned tag) into evals/corpora/commons-lang.
# Idempotent: does nothing when the clone already exists at the pinned commit.
set -eu
tag=rel/commons-lang-3.17.0
url=https://github.com/apache/commons-lang.git
evals=$(cd "$(dirname "$0")/.." && pwd)
dest="$evals/corpora/commons-lang"
if [ -d "$dest/.git" ]; then
    want=$(git -C "$dest" rev-parse -q --verify "refs/tags/$tag^{commit}" 2>/dev/null || true)
    have=$(git -C "$dest" rev-parse HEAD)
    if [ -n "$want" ] && [ "$want" = "$have" ]; then
        echo "corpus ready: $dest at $have"
        exit 0
    fi
    echo "corpus at $dest is not at $tag; recloning"
    rm -rf "$dest"
fi
mkdir -p "$evals/corpora"
git clone -q --depth 1 --branch "$tag" "$url" "$dest"
echo "corpus ready: $dest at $(git -C "$dest" rev-parse HEAD)"
