#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# vivac-pc-windows: the closed set of window actions the phone may ask for
# (focus, close, move, capture), against fake hyprctl and grim. An address the
# compositor does not list, or one outside the twenty workspaces, never reaches
# a dispatcher (S5); a capture stays within the phone's set of ten.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-pc-windows"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
[[ -x "$tool" ]] || fail "vivac-pc-windows does not exist or is not executable"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-windows.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin" "$sandbox/run"
cat >"$sandbox/bin/hyprctl" <<'FAKE'
#!/usr/bin/env bash
case "$*" in
'-j clients') cat "$STATE_DIR/clients.json"; exit 0 ;;
'-j monitors') cat "$STATE_DIR/monitors.json"; exit 0 ;;
'-j activewindow') cat "$STATE_DIR/active.json"; exit 0 ;;
esac
printf 'hyprctl %s\n' "$*" >>"$CALLS"
printf 'ok\n'
FAKE
cat >"$sandbox/bin/grim" <<'FAKE'
#!/usr/bin/env bash
printf 'grim %s\n' "$*" >>"$CALLS"
[[ -n "${GRIM_FAIL:-}" ]] && exit 1
printf 'JPEGDATA'
FAKE
chmod +x "$sandbox/bin"/*
export STATE_DIR="$sandbox/state" CALLS="$sandbox/calls" XDG_RUNTIME_DIR="$sandbox/run"
export PATH="$sandbox/bin:$PATH" VIVAC_HYPR_IPC_MODE=lua VIVAC_WINDOWS_SETTLE=0
mkdir -p "$STATE_DIR"
# 0xa1 on 11 (hidden), 0xa2 on 13 (shown on the phone), 0xb1 on 3 (the computer's).
cat >"$STATE_DIR/clients.json" <<'JSON'
[{"address":"0xa1","mapped":true,"workspace":{"id":11,"name":"11"},"at":[10,20],"size":[300,200],"class":"kitty","title":"one"},
 {"address":"0xa2","mapped":true,"workspace":{"id":13,"name":"13"},"at":[100,200],"size":[800,600],"class":"firefox","title":"two"},
 {"address":"0xb1","mapped":true,"workspace":{"id":3,"name":"3"},"at":[0,0],"size":[100,100],"class":"kitty","title":"mine"},
 {"address":"0xc1","mapped":true,"workspace":{"id":-98,"name":"special:magic"},"at":[0,0],"size":[100,100],"class":"kitty","title":"aside"}]
JSON
cat >"$STATE_DIR/monitors.json" <<'JSON'
[{"name":"HDMI-A-1","activeWorkspace":{"id":3}},{"name":"VIVAC-PHONE","activeWorkspace":{"id":13}}]
JSON
printf '{"address":"0xb1"}\n' >"$STATE_DIR/active.json"
: >"$CALLS"

run() { "$tool" "$@"; }
dispatched() { [[ -e "$CALLS" ]] && rg -q '^hyprctl dispatch' "$CALLS"; }
expect_call() { rg -qxF -- "hyprctl dispatch $1" "$CALLS" || fail "$2: $(tr '\n' '|' <"$CALLS")"; }
refused() { # refused WHY ARGS...: rc != 0 and nothing dispatched
	local why="$1" rc=0
	shift
	: >"$CALLS"
	run "$@" >/dev/null 2>&1 || rc=$?
	((rc != 0)) || fail "$why: accepted ($*)"
	! dispatched || fail "$why: dispatched ($*): $(tr '\n' '|' <"$CALLS")"
}

# focus, close, move: keyed by address.
run focus 0xa1 || fail "focus refused"
expect_call 'hl.dsp.focus({ window = "address:0xa1" })' "focus"
: >"$CALLS"
run close 0xa2 || fail "close refused"
expect_call 'hl.dsp.window.close({ window = "address:0xa2" })' "close is not keyed by address"
[[ "$(wc -l <"$CALLS")" == 1 ]] || fail "close dispatched more than the close: $(tr '\n' '|' <"$CALLS")"
: >"$CALLS"
run move 0xa2 15 || fail "move refused"
expect_call 'hl.dsp.window.move({ workspace = 15, follow = false, window = "address:0xa2" })' "move is not keyed or not silent"

# send: an agent session's window goes to any of the twenty workspaces, from any of them (the bridge only asks for
# a window it just resolved as an agent's); still keyed, silent, and only for a window that exists.
: >"$CALLS"
run send 0xb1 15 || fail "send from the computer's own set refused"
expect_call 'hl.dsp.window.move({ workspace = 15, follow = false, window = "address:0xb1" })' "send is not keyed or not silent"
: >"$CALLS"
run send 0xa2 3 || fail "send out of the phone's set refused"
expect_call 'hl.dsp.window.move({ workspace = 3, follow = false, window = "address:0xa2" })' "send to the computer's set"
refused "send to workspace 0" send 0xa2 0
refused "send past the twenty" send 0xa2 21
refused "send to a non-number" send 0xa2 x
refused "send an unknown address" send 0xff 3
refused "send with no workspace" send 0xa2

# The other ten workspaces are within reach too: the phone lists all twenty (n rest).
: >"$CALLS"
run focus 0xb1 || fail "focus on the other set refused"
expect_call 'hl.dsp.focus({ window = "address:0xb1" })' "focus on the other set"
: >"$CALLS"
run close 0xb1 || fail "close on the other set refused"
expect_call 'hl.dsp.window.close({ window = "address:0xb1" })' "close on the other set"
: >"$CALLS"
run move 0xb1 12 || fail "move from the other set refused"
expect_call 'hl.dsp.window.move({ workspace = 12, follow = false, window = "address:0xb1" })' "move from the other set"
: >"$CALLS"
run move 0xa2 3 || fail "move to the other set refused"
expect_call 'hl.dsp.window.move({ workspace = 3, follow = false, window = "address:0xa2" })' "move to the other set"

# Unknown, outside the twenty, malformed: no dispatch at all.
refused "unknown address" close 0xff
refused "a window on a special workspace" close 0xc1
refused "a window on a special workspace (focus)" focus 0xc1
refused "move a window on a special workspace" move 0xc1 12
refused "move to workspace 0" move 0xa2 0
refused "move past the twenty" move 0xa2 21
refused "move to a non-number" move 0xa2 x
refused "uppercase address" close 0xA2
refused "address with a command" close '0xa2; rm -rf x'
refused "no address" close
refused "no workspace" move 0xa2
refused "unknown verb" kill 0xa2
refused "unknown verb (none)"

# The phone's set follows the swap (Super+Alt+Tab): 1-10 are the phone's then, and the only ones it captures.
: >"$XDG_RUNTIME_DIR/vivac-phone-screen.swapped"
refused "capture of a window of the swapped-out set" capture 0xa2
: >"$CALLS"
run close 0xa2 || fail "swapped set: a window of the other ten was refused"
expect_call 'hl.dsp.window.close({ window = "address:0xa2" })' "swapped set close"
rm -f "$XDG_RUNTIME_DIR/vivac-phone-screen.swapped"

# capture: a window already shown is framed as it is.
: >"$CALLS"
out="$(run capture 0xa2)" || fail "capture refused"
[[ "$out" == JPEGDATA ]] || fail "capture did not print the JPEG: $out"
rg -qxF 'grim -g 100,200 800x600 -s 0.5 -t jpeg -q 70 -' "$CALLS" || fail "grim framing: $(tr '\n' '|' <"$CALLS")"
! dispatched || fail "a shown window was focused to be captured: $(tr '\n' '|' <"$CALLS")"
# ... a hidden one is focused first.
: >"$CALLS"
run capture 0xa1 >/dev/null || fail "capture of a hidden window refused"
[[ "$(sed -n 1p "$CALLS")" == 'hyprctl dispatch hl.dsp.focus({ window = "address:0xa1" })' ]] || fail "hidden window not focused before grim: $(tr '\n' '|' <"$CALLS")"
rg -qxF 'grim -g 10,20 300x200 -s 0.5 -t jpeg -q 70 -' "$CALLS" || fail "grim framing (hidden): $(tr '\n' '|' <"$CALLS")"
# ... grim failing is a failure for the caller (the pad answers "i ADDR none").
: >"$CALLS"
GRIM_FAIL=1 run capture 0xa2 >/dev/null 2>&1 && fail "a failed grim looked like success"
refused "capture of a foreign window" capture 0xb1
! rg -q '^grim' "$CALLS" || fail "grim ran for a foreign window"

# The fallback (focus, act, restore) for a compositor where the keyed forms do not hold.
export VIVAC_WINDOWS_KEYED=0
printf '{"address":"0xb1"}\n' >"$STATE_DIR/active.json"
: >"$CALLS"
run close 0xa2 || fail "fallback close refused"
[[ "$(tr '\n' '|' <"$CALLS")" == 'hyprctl dispatch hl.dsp.focus({ window = "address:0xa2" })|hyprctl dispatch hl.dsp.window.close()|hyprctl dispatch hl.dsp.focus({ window = "address:0xb1" })|' ]] || fail "fallback close: $(tr '\n' '|' <"$CALLS")"
: >"$CALLS"
run move 0xa2 15 || fail "fallback move refused"
[[ "$(tr '\n' '|' <"$CALLS")" == 'hyprctl dispatch hl.dsp.focus({ window = "address:0xa2" })|hyprctl dispatch hl.dsp.window.move({ workspace = 15 })|hyprctl dispatch hl.dsp.focus({ window = "address:0xb1" })|' ]] || fail "fallback move: $(tr '\n' '|' <"$CALLS")"
refused "fallback: a window on a special workspace" close 0xc1
unset VIVAC_WINDOWS_KEYED
echo "ok: vivac-pc-windows"
