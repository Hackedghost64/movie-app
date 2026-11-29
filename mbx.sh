#!/usr/bin/env bash
# Easy root launcher for MovieBox terminal app (TUI) and proxy server.
# Examples:
#   ./mbx.sh                 # Auto-starts gateway & launches terminal UI
#   ./mbx.sh proxy           # Hosts media proxy server on 0.0.0.0:8399
#   ./mbx.sh play "dark" 1x1 # One-shot stream in mpv/vlc
#   ./mbx.sh dl "dark" 1x1   # One-shot download
set -e
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR/wrapper"
exec python3 -m moviebox_wrapper "$@"
