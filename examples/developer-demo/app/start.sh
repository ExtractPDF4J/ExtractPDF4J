#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
python3 setup_engine.py
exec python3 server.py
