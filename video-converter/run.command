#!/usr/bin/env sh
# VidForge launcher for macOS / Linux
cd "$(dirname "$0")" || exit 1
exec python3 app.py "$@"
