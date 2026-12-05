#!/bin/sh
# Tests the eval runner against a fake claude (no real Claude sessions). Needs python3, git, and JDK 21+.
exec python3 "$(dirname "$0")/test/test_runner.py" "$@"
