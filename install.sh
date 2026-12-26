#!/usr/bin/env bash
set -e

# Universal one-command installer for Screenplay CLI & streaming gateway.
# Works on Linux, macOS, WSL, and Android (Termux).

REPO_URL="https://github.com/Hackedghost64/movie-app.git"
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" 2>/dev/null && pwd || pwd)"

if ! command -v python3 >/dev/null 2>&1; then
  echo "Error: python3 is required."
  exit 1
fi

PIP_CMD="python3 -m pip"
USER_FLAG="--user"
if [[ -n "$PREFIX" && -d "$PREFIX" ]] || [[ -d "/data/data/com.termux" ]]; then
  USER_FLAG=""
fi

if [[ -f "$DIR/cli.py" && -f "$DIR/wrapper/pyproject.toml" ]]; then
  echo "Installing Screenplay gateway & CLI from local checkout ($DIR)..."
else
  if ! command -v git >/dev/null 2>&1; then
    echo "Error: git is required for remote installation."
    exit 1
  fi
  INSTALL_DIR="${SCREENPLAY_HOME:-$HOME/.screenplay/repo}"
  mkdir -p "$(dirname "$INSTALL_DIR")"
  if [[ -d "$INSTALL_DIR/.git" ]]; then
    echo "Updating Screenplay repo in $INSTALL_DIR..."
    git -C "$INSTALL_DIR" pull --ff-only
  else
    echo "Cloning Screenplay from GitHub ($REPO_URL) into $INSTALL_DIR..."
    git clone --depth 1 "$REPO_URL" "$INSTALL_DIR"
  fi
  DIR="$INSTALL_DIR"
fi

if ! $PIP_CMD install $USER_FLAG --force-reinstall "$DIR/wrapper"; then
  echo "Retrying gateway install without build isolation..."
  $PIP_CMD install $USER_FLAG --no-build-isolation --no-deps --force-reinstall "$DIR/wrapper"
fi

if ! python3 -c "import requests" >/dev/null 2>&1; then
  echo "Installing requests dependency for screenplay CLI..."
  $PIP_CMD install $USER_FLAG requests
fi

BIN_DIR="$HOME/.local/bin"
if [[ -n "$PREFIX" && -d "$PREFIX/bin" ]]; then
  BIN_DIR="$PREFIX/bin"
fi
mkdir -p "$BIN_DIR"
chmod +x "$DIR/cli.py"
ln -sf "$DIR/cli.py" "$BIN_DIR/screenplay"
ln -sf "$DIR/cli.py" "$BIN_DIR/screenplay-cli"

echo ""
echo "✓ Screenplay installed globally!"
if [[ -z "$USER_FLAG" ]]; then
  echo "  Run: screenplay                (interactive CLI)"
  echo "  Run: screenplay-gateway proxy  (host media proxy server)"
else
  if [[ ":$PATH:" != *":$HOME/.local/bin:"* ]]; then
    echo "  Note: Add ~/.local/bin to your PATH to run 'screenplay' from anywhere:"
    echo "    export PATH=\"\$HOME/.local/bin:\$PATH\""
  fi
  echo "  Run: screenplay                (interactive CLI)"
  echo "  Run: screenplay-gateway proxy  (host media proxy server)"
fi
