#!/bin/sh
# Runs the eval task set in both arms. Usage: evals/run.sh [--tasks a,b] [--runs N] [--hook-arm] [--help]
exec python3 "$(dirname "$0")/run.py" "$@"
