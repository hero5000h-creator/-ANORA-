#!/usr/bin/env sh
# Build ANORA's code map with Graphify (local, no LLM, nothing leaves the machine).
# Install once:  uv tool install graphifyy   (or: pipx install graphifyy)
set -e
cd "$(dirname "$0")/.."
python3 tools/graph_app_js.py
graphify update . --force
