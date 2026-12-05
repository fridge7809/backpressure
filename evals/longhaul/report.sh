#!/bin/sh
# See README.md. Python 3 stdlib only.
exec python3 "$(dirname "$0")/lib/report.py" "$@"
