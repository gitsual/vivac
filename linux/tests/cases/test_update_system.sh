#!/usr/bin/env bash
# Real package managers are mocked by the Python regression suite.
set -Eeuo pipefail
repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
python3 "$repo_root/tests/test_update_system.py" -v
bash -n "$repo_root/dotfiles/waybar/.config/waybar/scripts/update-system.sh"
if command -v shellcheck >/dev/null 2>&1; then
  shellcheck "$repo_root/dotfiles/waybar/.config/waybar/scripts/update-system.sh"
fi
