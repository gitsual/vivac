#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The phone as a screen swaps its set with the computer's (vivac-phone-screen
# swap, Super+Alt+Tab): 1-10 go to the phone and 11-20 come to the computer,
# and back. The keys keep their numbers (Super+number 1-10, Alt+number
# 11-20); each bar shows the set in front of it. Unplugged (off), every
# workspace 1-20 comes back to the computer and the swap ends.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-phone-screen"
scripts="$repo_root/dotfiles/waybar/.config/waybar/scripts"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-swap.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin" "$sandbox/run" "$sandbox/cfg/hypr/generated"
calls="$sandbox/calls"
cat >"$sandbox/bin/adb" <<'FAKE'
#!/usr/bin/env bash
[[ "$*" == devices ]] && { printf 'List of devices attached\n'; exit 0; }
printf 'adb %s\n' "$*" >>"$CALLS"
FAKE
cat >"$sandbox/bin/hyprctl" <<'FAKE'
#!/usr/bin/env bash
[[ "$*" == 'monitors -j' ]] && { printf '%s\n' "$MONITORS"; exit 0; }
[[ "$*" == 'workspaces -j' ]] && { printf '%s\n' "$WORKSPACES"; exit 0; }
[[ "$*" == 'getoption general:gaps_out -j' ]] && { printf '{"option": "general:gaps_out", "css": "15 15 15 15", "set": true }\n'; exit 0; }
printf 'hyprctl %s\n' "$*" >>"$CALLS"
FAKE
for prog in pkill notify-send systemctl; do
	printf '#!/usr/bin/env bash\nprintf "%s %%s\\n" "$*" >>"$CALLS"\n' "$prog" >"$sandbox/bin/$prog"
done
chmod +x "$sandbox/bin"/*
export PATH="$sandbox/bin:$PATH" CALLS="$calls" ADB="$sandbox/bin/adb" XDG_RUNTIME_DIR="$sandbox/run"
export XDG_CONFIG_HOME="$sandbox/cfg" I18N_DIR="$repo_root/i18n" LANG=en_US.UTF-8 VIVAC_HYPR_IPC_MODE=lua
export MONITORS='[{"name":"HDMI-A-1","x":0,"width":1920,"scale":1.0,"activeWorkspace":{"id":3}},{"name":"VIVAC-PHONE","x":1920,"width":2268,"scale":2.0,"activeWorkspace":{"id":12}}]'
export WORKSPACES='[{"id":3,"monitor":"HDMI-A-1"},{"id":7,"monitor":"HDMI-A-1"},{"id":12,"monitor":"VIVAC-PHONE"},{"id":15,"monitor":"VIVAC-PHONE"}]'
swapped="$sandbox/run/vivac-phone-screen.swapped"
has() { grep -qF -- "$1" "$calls" || fail "$2: $(cat "$calls")"; }
move() { printf 'hyprctl dispatch hl.dsp.workspace.move({ workspace = "%s", monitor = "%s" })' "$1" "$2"; }

# Not a screen: nothing to swap, said out loud.
: >"$calls"
"$tool" swap 2>/dev/null || true
! grep -q '^hyprctl' "$calls" || fail "swapped with no phone screen: $(cat "$calls")"
[[ ! -e "$swapped" ]] || fail "a swap was kept with no phone screen"

# Swap: 1-10 to the phone, 11-20 to the computer, the screens crossed (each
# shows what the other showed); the rules for workspaces made later follow; the bars told.
printf 'PHONE1\n' >"$sandbox/run/vivac-phone-screen.pid"
: >"$calls"
"$tool" swap || fail "swap failed"
[[ -e "$swapped" ]] || fail "the swap was not kept"
has "$(move 3 VIVAC-PHONE)" "3 did not go to the phone"
has "$(move 7 VIVAC-PHONE)" "7 did not go to the phone"
has "$(move 12 HDMI-A-1)" "12 did not come to the computer"
has "$(move 15 HDMI-A-1)" "15 did not come to the computer"
has 'hyprctl eval hl.workspace_rule({ workspace = "1", monitor = "VIVAC-PHONE", default = true })' "new 1-10 would not open on the phone"
has 'hyprctl eval hl.workspace_rule({ workspace = "20", monitor = "HDMI-A-1" })' "new 11-20 would not open on the computer"
has 'pkill -RTMIN+1 waybar' "the bars were not told"
# A window that changed monitors may keep the other monitor's scale (kitty
# drew its text at half size on the phone): every window is laid out again
# once the moves are done, by nudging the outer gap and putting it back.
nudge="$(grep -n 'hl.config({ general = { gaps_out = 16 } })' "$calls" | cut -d: -f1 || true)"
back="$(grep -n 'hl.config({ general = { gaps_out = 15 } })' "$calls" | cut -d: -f1 || true)"
moved="$(grep -n 'workspace.move' "$calls" | tail -1 | cut -d: -f1)"
[[ -n "$nudge" && -n "$back" && "$nudge" -gt "$moved" && "$back" -gt "$nudge" ]] ||
	fail "the windows were not laid out again after the swap: $(cat "$calls")"
focus3="$(grep -n 'focus({ workspace = 3 })' "$calls" | cut -d: -f1)"
focus12="$(grep -n 'focus({ workspace = 12 })' "$calls" | cut -d: -f1)"
[[ -n "$focus3" && -n "$focus12" && "$focus3" -lt "$focus12" ]] ||
	fail "the screens did not cross (the computer's 3 on the phone, the phone's 12 here, focused last): $(cat "$calls")"

# The bars: the computer's buttons are 11-20, the phone's 1-10.
printf '{"active": 13, "workspaces": [{"id": 13, "windows": []}]}\n' >"$sandbox/cache"
export WS_CACHE="$sandbox/cache" WS_ICONS="$repo_root/dotfiles/waybar/.config/waybar/workspace-icons.json"
out="$("$scripts/ws-render.sh" 3)"
jq -e '.text | contains("13")' <<<"$out" >/dev/null || fail "the computer's button 3 is not 13 when swapped: $out"
out="$("$scripts/ws-render.sh" --phone 3)"
jq -e '.text | startswith("3")' <<<"$out" >/dev/null || fail "the phone's button 3 is not 3 when swapped: $out"
: >"$calls"
"$scripts/ws-go.sh" 3
has 'hyprctl dispatch hl.dsp.focus({ workspace = 13 })' "a click on the computer's 3 does not go to 13 when swapped"
"$scripts/ws-go.sh" --phone 3
has 'hyprctl dispatch hl.dsp.focus({ workspace = 3 })' "a click on the phone's 3 does not go to 3 when swapped"

# Swap back.
export MONITORS='[{"name":"HDMI-A-1","x":0,"width":1920,"scale":1.0,"activeWorkspace":{"id":12}},{"name":"VIVAC-PHONE","x":1920,"width":2268,"scale":2.0,"activeWorkspace":{"id":3}}]'
export WORKSPACES='[{"id":3,"monitor":"VIVAC-PHONE"},{"id":12,"monitor":"HDMI-A-1"}]'
: >"$calls"
"$tool" swap || fail "swap back failed"
[[ ! -e "$swapped" ]] || fail "the swap stayed after swapping back"
has "$(move 3 HDMI-A-1)" "3 did not come back to the computer"
has "$(move 12 VIVAC-PHONE)" "12 did not go back to the phone"
has 'hyprctl eval hl.workspace_rule({ workspace = "11", monitor = "VIVAC-PHONE", default = true })' "new 11-20 would not open on the phone again"

# Unplugged while swapped: every workspace 1-20 to the computer, the swap over.
"$tool" swap >/dev/null
export WORKSPACES='[{"id":3,"monitor":"VIVAC-PHONE"},{"id":12,"monitor":"HDMI-A-1"},{"id":18,"monitor":"VIVAC-PHONE"}]'
: >"$calls"
SERIAL='' "$tool" toggle 2>/dev/null || true
[[ ! -e "$swapped" ]] || fail "the swap outlived the phone"
has "$(move 3 HDMI-A-1)" "3 stayed on the gone phone"
has "$(move 18 HDMI-A-1)" "18 stayed on the gone phone"
has 'hyprctl eval hl.workspace_rule({ workspace = "18", monitor = "HDMI-A-1" })' "a new 18 would look for the gone phone"
off_line="$(grep -n 'output remove' "$calls" | cut -d: -f1)"
last_move="$(grep -n 'workspace.move' "$calls" | tail -1 | cut -d: -f1)"
[[ -n "$off_line" && "$last_move" -lt "$off_line" ]] || fail "the workspaces were not brought back before the phone's monitor went"

# The key, while the phone is a screen.
grep -qF 'rule "hl.bind(\"SUPER + ALT + Tab\", hl.dsp.exec_cmd(\"$self swap\"))"' "$tool" || fail "Super+Alt+Tab does not swap"
grep -qF 'rule "hl.unbind(\"SUPER + ALT + Tab\")"' "$tool" || fail "Super+Alt+Tab outlives the phone screen"

echo "phone swap: Super+Alt+Tab trades 1-10 and 11-20 between computer and phone; unplugged, all come home"
