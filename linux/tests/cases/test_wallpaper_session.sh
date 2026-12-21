#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The wallpaper replaces only its own session's swaybg. A nested Hyprland runs
# wallpaper.sh too; it must leave the outer session's swaybg alive, or closing
# the nested one leaves the outer desktop with no wallpaper at all.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
script="$repo_root/dotfiles/hypr/.config/hypr/scripts/wallpaper.sh"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-wallpaper.XXXXXX")"
trap '{ pkill -f -- "$sandbox"; } 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin" "$sandbox/home/.local/share/wallpapers" "$sandbox/run"
: >"$sandbox/home/.local/share/wallpapers/bad-romance.png"
# A fake swaybg: its process name is swaybg, and its arguments carry the
# sandbox path so the trap can find it.
printf '#!/bin/bash\ntrap "kill \$! 2>/dev/null; exit 0" TERM\nsleep 300 & wait\n' >"$sandbox/bin/swaybg"
chmod +x "$sandbox/bin/swaybg"

# Unique display names, so no real session's swaybg can ever match.
outer="wayland-test-outer-$$"
nested="wayland-test-nested-$$"

WAYLAND_DISPLAY="$outer" "$sandbox/bin/swaybg" "$sandbox" &
outer_pid=$!
WAYLAND_DISPLAY="$nested" "$sandbox/bin/swaybg" "$sandbox" &
old_nested_pid=$!
sleep 0.3

HOME="$sandbox/home" XDG_RUNTIME_DIR="$sandbox/run" XDG_CONFIG_HOME="$sandbox/home/.config" \
	VIVAC_REPO="$sandbox/no-repo" WAYLAND_DISPLAY="$nested" PATH="$sandbox/bin:$PATH" \
	bash "$script" "$sandbox" &
new_pid=$!
sleep 0.5

kill -0 "$outer_pid" 2>/dev/null || fail "the outer session's swaybg was killed"
! kill -0 "$old_nested_pid" 2>/dev/null || fail "the session's own old swaybg was not replaced"
kill -0 "$new_pid" 2>/dev/null || fail "no new swaybg was started"
exit 0
