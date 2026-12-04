#!/usr/bin/env bash
# Easy root launcher for MovieBox Terminal CLI (Tier 1).
# Examples:
#   ./mbx.sh                    # Interactive menu
#   ./mbx.sh watch "inception"  # Search & stream in mpv/vlc
#   ./mbx.sh dl "dark" -s 1     # Resumable batch download
#   ./mbx.sh search "matrix"    # Search catalog
#   ./mbx.sh continue           # Resume last watched
#   ./mbx.sh info "dark"        # Inspect title metadata
set -e
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"
exec python3 "$DIR/cli.py" "$@"
