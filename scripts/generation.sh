#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 -c 'import sys; sys.path.insert(0,"server"); from generation_server import configuration; configuration()'
python3 scripts/connect_generation.py "$@"
exec python3 server/generation_server.py
