#!/usr/bin/env bash
set -euo pipefail

# Keep the established entry point, including when invoked from a fixture checkout.
exec python3 -I "$(dirname "${BASH_SOURCE[0]}")/flyway-dupe-checker.py" "$@"
