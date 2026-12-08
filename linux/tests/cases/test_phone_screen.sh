#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The phone as one more screen (vivac-phone-screen): against fake adb,
# hyprctl, wayvnc and waybar. On: a virtual monitor VIVAC-PHONE is created
# right of the monitors there are, at the phone's size and a scale it reads
# well at; those monitors are pinned where they were; workspaces 11-20 are
# the phone's and 1-10 stay on the computer's monitor; the phone gets its own
# bar; the screen is served on 127.0.0.1 only and reaches the phone over USB
# (adb reverse), where the viewer opens, and the phone is turned to
# landscape and held there. Off (again, or the phone unplugged):
# all of it undone. No phone, nothing is created. SUPER+ALT+number goes to
# the phone's workspaces.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-phone-screen"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-screen.XXXXXX")"
auto_pid=""
trap '{ [[ -z "$auto_pid" ]] || kill "$auto_pid"; pkill -f -- "$sandbox"; } 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin" "$sandbox/run"
calls="$sandbox/calls"
cat >"$sandbox/bin/adb" <<'FAKE'
#!/usr/bin/env bash
if [[ "$*" == devices ]]; then
	printf 'List of devices attached\n'
	# BLIPS: how many times in a row the phone is missing first (a USB blip).
	if [[ -n "${BLIPS:-}" ]]; then
		n="$(cat "$BLIPFILE" 2>/dev/null || echo 0)"
		printf '%s\n' "$((n + 1))" >"$BLIPFILE"
		((n < BLIPS)) && exit 0
	fi
	serial="${SERIAL:-}"
	[[ -n "${SERIAL_FILE:-}" ]] && serial="$(cat "$SERIAL_FILE")"
	[[ -n "$serial" ]] && printf '%s\tdevice\n' "$serial"
	exit 0
fi
printf 'adb %s\n' "$*" >>"$CALLS"
# The phone's rotation, as Android prints it: "free", or "lock N".
[[ "$*" == *'shell cmd window user-rotation' ]] && printf '%s\n' "${ROTATION:-free}"
# The USB forwards adb holds: the screen's, unless NOFORWARD says it is gone.
[[ "$*" == *'reverse --list' && -z "${NOFORWARD:-}" ]] && printf 'UsbFfs tcp:5900 tcp:5900\n'
[[ "$*" == *'shell wm size' ]] && printf 'Physical size: 1080x2400\n'
# The app in front, as dumpsys prints it: FOCUS names its package.
[[ "$*" == *'shell dumpsys window' ]] && printf '  mCurrentFocus=Window{93b3450 u0 %s/%s.Main}\n' "${FOCUS:-com.gaurav.avnc}" "${FOCUS:-com.gaurav.avnc}"
[[ "$*" == *'shell settings get global stay_on_while_plugged_in' ]] && printf '%s\n' "${STAYON:-0}"
[[ "$*" == *'shell settings get system screen_off_timeout' ]] && printf '30000\n'
[[ "$*" == *'shell settings get system screen_brightness' ]] && printf '60\n'
# The camera cutout, as dumpsys prints it in portrait: 132 px at the top.
[[ "$*" == *'shell dumpsys window displays' ]] && printf '      mDisplayCutout=DisplayCutout{insets=Rect(0, %s - 0, 0) waterfall=Insets{}}\n' "${CUTOUT:-132}"
exit 0
FAKE
cat >"$sandbox/bin/hyprctl" <<'FAKE'
#!/usr/bin/env bash
[[ "$*" == 'monitors -j' ]] && { printf '%s\n' "$MONITORS"; exit 0; }
[[ "$*" == 'workspaces -j' ]] && { printf '%s\n' "${WORKSPACES:-[]}"; exit 0; }
printf 'hyprctl %s\n' "$*" >>"$CALLS"
FAKE
# systemd-inhibit holds its lock for as long as the command it runs.
cat >"$sandbox/bin/systemd-inhibit" <<'FAKE'
#!/usr/bin/env bash
printf 'systemd-inhibit %s\n' "$*" >>"$CALLS"
exec sleep 300
FAKE
for prog in wayvnc waybar pkill notify-send; do
	printf '#!/usr/bin/env bash\nprintf "%s %%s\\n" "$*" >>"$CALLS"\n' "$prog" >"$sandbox/bin/$prog"
done
printf '#!/usr/bin/env bash\nprintf "wallpaper %%s\\n" "$([[ -e "$XDG_RUNTIME_DIR/vivac-phone-screen.nowall" ]] && echo without-phone || echo all)" >>"$CALLS"\n' >"$sandbox/bin/wallpaper"
chmod +x "$sandbox/bin"/*
export VIVAC_WALLPAPER="$sandbox/bin/wallpaper"
export PATH="$sandbox/bin:$PATH" CALLS="$calls" ADB="$sandbox/bin/adb" XDG_RUNTIME_DIR="$sandbox/run"
export XDG_STATE_HOME="$sandbox/state" XDG_CONFIG_HOME="$sandbox/cfg-hypr" I18N_DIR="$repo_root/i18n" LANG=en_US.UTF-8 VIVAC_PHONE_SCREEN_CHECK=0.2 VIVAC_HYPR_IPC_MODE=lua
export MONITORS='[{"name":"HDMI-A-1","width":1920,"height":1080,"refreshRate":60.0,"x":0,"y":0,"scale":1.0,"activeWorkspace":{"id":3}}]'
state="$sandbox/run/vivac-phone-screen.pid"
settle() { sleep 0.4; }
has() { grep -qF -- "$1" "$calls" || fail "$2: $(cat "$calls")"; }

# No phone: nothing is created.
: >"$calls"
SERIAL='' "$tool" toggle 2>/dev/null && fail "the screen turned on without a phone"
settle
! grep -q 'output create\|^wayvnc\|^waybar' "$calls" || fail "something started without a phone: $(cat "$calls")"

# On. The new monitor grabbed workspace 2 before any rule placed it, and the
# computer was on its second set (11-20).
mkdir -p "$sandbox/cfg-hypr/hypr/generated"
printf -- '-- second set\n' >"$sandbox/cfg-hypr/hypr/generated/ws_set.lua"
: >"$calls"
WORKSPACES='[{"id":2,"monitor":"VIVAC-PHONE"},{"id":3,"monitor":"HDMI-A-1"},{"id":13,"monitor":"HDMI-A-1"}]' SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn on"
settle
has 'hyprctl output create headless VIVAC-PHONE' "no virtual monitor was created"
has 'hl.monitor({ output = "HDMI-A-1", mode = "1920x1080@60", position = "0x0", scale = "1" })' "the computer's monitor was not pinned where it was"
# The phone's monitor shows no wallpaper and a flat 010203 (the phone keys
# that colour to transparent): the wallpaper is redrawn without it BEFORE the
# monitor exists, and Hyprland's own background is that colour while on.
has 'wallpaper without-phone' "the wallpaper was not taken off the phone's monitor"
has 'background_color = 0xff010203, disable_hyprland_logo = true, force_default_wallpaper = 0' "the phone's background is not a bare 010203"
[[ "$(rg -n 'wallpaper without-phone|output create' "$calls" | head -1)" == *'wallpaper'* ]] || fail "wallpaper redrawn after the monitor was created"
# The phone's size less its camera cutout: the viewer then fills it edge to
# edge instead of shrinking the screen to clear the cutout.
has 'hl.monitor({ output = "VIVAC-PHONE", mode = "2268x1080@60", position = "1920x0", scale = "2" })' "the phone's monitor is not right of it at the phone's usable size and scale"
has 'hl.workspace_rule({ workspace = "11", monitor = "VIVAC-PHONE", default = true })' "workspace 11 is not the phone's first"
has 'hl.workspace_rule({ workspace = "20", monitor = "VIVAC-PHONE" })' "workspace 20 is not the phone's"
has 'hl.workspace_rule({ workspace = "1", monitor = "HDMI-A-1" })' "workspace 1 does not stay on the computer"
has 'hl.workspace_rule({ workspace = "10", monitor = "HDMI-A-1" })' "workspace 10 does not stay on the computer"
# Rules only place workspaces made later: the one it grabbed goes back, the
# phone shows 11 and the computer keeps showing what it was.
has 'hyprctl dispatch hl.dsp.workspace.move({ workspace = "2", monitor = "HDMI-A-1" })' "workspace 2 stayed on the phone"
! grep -qF 'workspace.move({ workspace = "3"' "$calls" || fail "a workspace already on the computer was moved: $(cat "$calls")"
# 11-20 opened on the computer while there was no phone go to the phone.
has 'hyprctl dispatch hl.dsp.workspace.move({ workspace = "13", monitor = "VIVAC-PHONE" })' "workspace 13 stayed on the computer"
has 'hyprctl dispatch hl.dsp.focus({ workspace = 11 })' "the phone does not show workspace 11"
[[ "$(grep -F 'hyprctl dispatch hl.dsp.focus' "$calls" | tail -1)" == 'hyprctl dispatch hl.dsp.focus({ workspace = 3 })' ]] ||
	fail "the computer does not keep the workspace it showed: $(cat "$calls")"
grep -q '^waybar .*waybar/phone/config' "$calls" || fail "the phone has no bar of its own: $(cat "$calls")"
has 'wayvnc -o VIVAC-PHONE 127.0.0.1 5900' "the screen is not served on 127.0.0.1 only"
has 'adb -s PHONE1 reverse tcp:5900 tcp:5900' "the phone does not reach the screen over USB"
has 'vnc://127.0.0.1:5900' "the viewer was not opened on the phone"
[[ -s "$state" ]] || fail "the mode left no watcher"
# Plugging the phone in does not turn it: the phone stays as its owner holds
# it. Only the viewer turns to landscape (its own setting), while it is open.
! grep -q 'user-rotation' "$calls" || fail "plugging the phone in turned it: $(cat "$calls")"
# A screen does not go dark while it is in use: the phone stays awake on the
# cable and is woken now.
has 'adb -s PHONE1 shell svc power stayon usb' "the phone may sleep while it is a screen"
has 'adb -s PHONE1 shell input keyevent KEYCODE_WAKEUP' "the phone was not woken"
# Awake is not enough: a Pixel still dims after its screen timeout, so the
# timeout is stretched and the brightness raised while it is a screen.
has 'adb -s PHONE1 shell settings put system screen_off_timeout 1800000' "the phone still dims after its timeout"
has 'adb -s PHONE1 shell settings put system screen_brightness 255' "the phone stays at its own low brightness"
# Nor does the computer lock or turn its screens off while the phone is one
# (the owner's choice: reading on the phone is not input here).
has 'systemd-inhibit --what=idle --who=vivac' "the computer may still go idle while the phone is a screen"
inhibitor="$(cat "$sandbox/run/vivac-phone-screen.inhibit" 2>/dev/null)"
[[ "$inhibitor" =~ ^[0-9]+$ ]] && kill -0 "$inhibitor" 2>/dev/null || fail "no idle lock is held: ${inhibitor:-none}"
# Alt+number and Alt+Shift+number are the configuration's own (always 11-20,
# wherever they are): the phone leaves them alone.
! grep -qF '"ALT + ' "$calls" || fail "the phone touched Alt+number: $(cat "$calls")"
# The computer's second set goes back to 1-10: 11-20 are the phone's now.
[[ ! -e "$sandbox/cfg-hypr/hypr/generated/ws_set.lua" ]] || fail "the computer kept its 11-20 set with the phone on"
# Super+Tab swaps the phone between this screen's viewer and Termux: the
# computer's mouse lives only inside the viewer, so the way back is a key.
has 'hl.bind("SUPER + Tab", hl.dsp.exec_cmd(' "Super+Tab does not swap the phone's app"
grep -F 'hl.bind("SUPER + Tab"' "$calls" | grep -qF 'vivac-phone-screen switch' || fail "Super+Tab does not run the switch"
# The viewer starts afresh: one left open from before keeps the zoom it had
# and shows the screen small.
stop="$(grep -n 'am force-stop com.gaurav.avnc' "$calls" | head -1 | cut -d: -f1)"
view="$(grep -n 'vnc://127.0.0.1:5900' "$calls" | head -1 | cut -d: -f1)"
[[ -n "$stop" && "$stop" -lt "$view" ]] || fail "the viewer was not started afresh: $(cat "$calls")"

# A reload of Hyprland keeps all of it: the rules are also written to a
# fragment the configuration reads on every reload.
fragment="$sandbox/cfg-hypr/hypr/generated/phone_screen.lua"
grep -q 'hl.monitor({ output = "VIVAC-PHONE", mode = "[0-9]*x1080@60", position = "1920x0", scale = "2" })' "$fragment" 2>/dev/null ||
	fail "the phone's monitor would not survive a reload of Hyprland"
grep -qF 'hl.workspace_rule({ workspace = "11", monitor = "VIVAC-PHONE", default = true })' "$fragment" ||
	fail "the phone's workspaces would not survive a reload"

# Off: everything undone.
: >"$calls"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn off"
settle
has 'hyprctl output remove VIVAC-PHONE' "the virtual monitor was not removed"
has 'wallpaper all' "the wallpaper was not given back to every monitor"
has 'background_color = 0xff111111, disable_hyprland_logo = false, force_default_wallpaper = -1' "the background was not restored"
[[ ! -e "$sandbox/run/vivac-phone-screen.nowall" ]] || fail "the no-wallpaper flag outlived the mode"
grep -q '^pkill .*wayvnc' "$calls" || fail "the screen was still served"
grep -q '^pkill .*waybar/phone/config' "$calls" || fail "the phone's bar was left"
has 'adb -s PHONE1 reverse --remove tcp:5900' "the USB forward was left"
[[ ! -e "$state" ]] || fail "the watcher was left"
[[ ! -e "$fragment" ]] || fail "the phone's rules would come back on the next reload"
! grep -q 'user-rotation' "$calls" || fail "turning off touched a rotation it never took: $(cat "$calls")"
has 'adb -s PHONE1 shell am force-stop com.gaurav.avnc' "the viewer was left open on a screen that is gone"
has 'adb -s PHONE1 shell settings put global stay_on_while_plugged_in 0' "the phone's own stay-awake setting was not given back"
has 'adb -s PHONE1 shell settings put system screen_off_timeout 30000' "the phone's own screen timeout was not given back"
has 'adb -s PHONE1 shell settings put system screen_brightness 60' "the phone's own brightness was not given back"
has 'hl.unbind("SUPER + Tab")' "Super+Tab was left bound"
! grep -qF '"ALT + ' "$calls" || fail "turning the phone off took Alt+number away: $(cat "$calls")"
kill -0 "$inhibitor" 2>/dev/null && fail "the idle lock outlived the phone screen"
[[ ! -e "$sandbox/run/vivac-phone-screen.inhibit" ]] || fail "the idle lock left its record"

# A rotation kept by an older version (which held the whole phone in
# landscape) is given back once, at the next off with the phone there.
: >"$calls"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn on (kept rotation)"
settle
printf 'lock 0\n' >"$sandbox/run/vivac-phone-screen.rotation"
: >"$calls"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn off (kept rotation)"
settle
has 'adb -s PHONE1 shell cmd window user-rotation lock 0' "a rotation kept by an older version was not given back"
[[ ! -e "$sandbox/run/vivac-phone-screen.rotation" ]] || fail "the kept rotation outlived its return"

# A USB blip (the phone gone for one check, then back) leaves it on: only a
# phone missing several checks in a row is taken as unplugged.
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn on before the blip"
settle
: >"$calls"
BLIPS=1 BLIPFILE="$sandbox/blips" SERIAL=PHONE1 "$tool" watch 2>/dev/null &
watcher=$!
sleep 1.2
kill "$watcher" 2>/dev/null || true
wait "$watcher" 2>/dev/null || true
[[ -s "$state" ]] || fail "a USB blip turned the phone screen off"
! grep -q 'output remove' "$calls" || fail "a USB blip removed the phone's monitor"
# Back from the blip, the USB forward is gone with the old connection: it is
# made again and the viewer reopened, or the phone says no server runs.
has 'adb -s PHONE1 reverse tcp:5900 tcp:5900' "after a USB blip the forward was not made again"
has 'vnc://127.0.0.1:5900' "after a USB blip the viewer was not reopened"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn off after the blip"
settle

# The forward lost with the phone still there (a blip shorter than a check, or
# adb's server restarted): made again, and nothing more, since whoever holds
# the phone may be in another app. With the forward there, nothing is redone.
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn on before the lost forward"
settle
: >"$calls"
NOFORWARD=1 SERIAL=PHONE1 "$tool" watch 2>/dev/null &
watcher=$!
sleep 0.7
kill "$watcher" 2>/dev/null || true
wait "$watcher" 2>/dev/null || true
has 'adb -s PHONE1 reverse tcp:5900 tcp:5900' "a forward lost with the phone there was not made again"
! grep -q 'vnc://' "$calls" || fail "a lost forward opened the viewer over whatever the phone shows"
: >"$calls"
SERIAL=PHONE1 "$tool" watch 2>/dev/null &
watcher=$!
sleep 0.7
kill "$watcher" 2>/dev/null || true
wait "$watcher" 2>/dev/null || true
! grep -q 'reverse tcp:5900 tcp:5900' "$calls" || fail "a forward still there was made again: $(cat "$calls")"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn off after the lost forward"
settle

# The phone unplugged while on: everything undone by the watcher.
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "the screen did not turn on again"
settle
: >"$calls"
SERIAL='' "$tool" watch 2>/dev/null || true
has 'hyprctl output remove VIVAC-PHONE' "unplugging the phone left the virtual monitor"
[[ ! -e "$sandbox/run/vivac-phone-screen.rotation" ]] || fail "unplugging kept a rotation that was never taken"

# auto, started with the session: the phone plugged in turns the screen on
# by itself, without opening anything on the phone, and says it is ready;
# unplugged, everything is undone; turned off by hand while plugged in, it
# stays off until the phone is plugged in again.
"$tool" toggle 2>/dev/null || true
settle
plugged="$sandbox/plugged"
: >"$plugged"
: >"$calls"
SERIAL_FILE="$plugged" VIVAC_PHONE_SCREEN_MISSES=1 "$tool" auto >/dev/null 2>&1 &
auto_pid=$!
sleep 0.5
printf 'PHONE1\n' >"$plugged"
sleep 1
has 'hyprctl output create headless VIVAC-PHONE' "plugging the phone in did not turn the screen on"
! grep -q 'vnc://' "$calls" || fail "plugging the phone in opened the viewer on it by itself: $(cat "$calls")"
grep -q '^notify-send .*phone.screen_ready\|^notify-send .*ready' "$calls" || fail "plugging the phone in did not say it is ready: $(cat "$calls")"
: >"$calls"
SERIAL_FILE="$plugged" "$tool" toggle 2>/dev/null
sleep 1
has 'hyprctl output remove VIVAC-PHONE' "turning it off by hand did nothing"
! grep -q 'output create' "$calls" || fail "auto turned it back on while still plugged in"
: >"$plugged"
sleep 1
printf 'PHONE1\n' >"$plugged"
sleep 1
has 'hyprctl output create headless VIVAC-PHONE' "plugging the phone in again did not turn it on"
: >"$calls"
: >"$plugged"
sleep 1
has 'hyprctl output remove VIVAC-PHONE' "unplugging the phone did not undo it"
kill "$auto_pid" 2>/dev/null || true
wait "$auto_pid" 2>/dev/null || true

# phone_screen_auto=false in the settings: auto does nothing.
mkdir -p "$sandbox/cfg/vivac"
printf 'phone_screen_auto=false\n' >"$sandbox/cfg/vivac/settings"
: >"$calls"
printf 'PHONE1\n' >"$plugged"
XDG_CONFIG_HOME="$sandbox/cfg" SERIAL_FILE="$plugged" timeout 1.5 "$tool" auto 2>/dev/null || true
! grep -q 'output create' "$calls" || fail "auto ran with phone_screen_auto=false"

# The link-off flag of the pad (vivac-pc-pad): while it is set the screen is
# not turned on by anyone but the user (toggle) and the watcher stands down.
flag="$sandbox/state/vivac/pc-pad/link-off"
mkdir -p "$(dirname "$flag")"
: >"$flag"
: >"$calls"
SERIAL=PHONE1 "$tool" on 2>/dev/null || true
settle
! grep -q 'output create' "$calls" || fail "on turned the screen on with the link off: $(cat "$calls")"
: >"$plugged"
printf 'PHONE1\n' >"$plugged"
SERIAL_FILE="$plugged" VIVAC_PHONE_SCREEN_MISSES=1 "$tool" auto >/dev/null 2>&1 &
auto_pid=$!
sleep 1
! grep -q 'output create' "$calls" || fail "auto turned the screen on with the link off: $(cat "$calls")"
rm -f "$flag"
sleep 1
has 'hyprctl output create headless VIVAC-PHONE' "link on did not count as the phone newly plugged in"
kill "$auto_pid" 2>/dev/null || true
wait "$auto_pid" 2>/dev/null || true
: >"$flag"
: >"$calls"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "toggle (off) refused with the link off"
settle
has 'hyprctl output remove VIVAC-PHONE' "toggle did not turn it off with the link off"
: >"$calls"
SERIAL=PHONE1 "$tool" toggle 2>/dev/null || fail "toggle (on) refused with the link off"
settle
has 'hyprctl output create headless VIVAC-PHONE' "toggle did not turn it on with the link off"
: >"$calls"
rc=0
SERIAL=PHONE1 timeout 3 "$tool" watch 2>/dev/null || rc=$?
((rc == 0)) || fail "watch kept running with the link off (rc $rc)"
! grep -q 'reverse tcp:5900' "$calls" || fail "watch made the forward with the link off: $(cat "$calls")"
: >"$calls"
SERIAL=PHONE1 "$tool" off 2>/dev/null || fail "off refused with the link off"
has 'hyprctl output remove VIVAC-PHONE' "off did not work with the link off"
rm -f "$flag"

# Only toggle, watch and auto.
"$tool" 3 2>/dev/null && fail "an unknown argument was accepted"

hypr="$repo_root/templates/hypr/.config/hypr/hyprland.lua.in"
for n in 1 2 3 4 5 6 7 8 9 10; do
	grep -qF "hl.bind(\"SUPER + ALT + $((n % 10))\", hl.dsp.focus({ workspace = $((10 + n)) }))" "$hypr" ||
		fail "SUPER+ALT+$((n % 10)) does not go to the phone's workspace $((10 + n))"
done

grep -qF 'pcall(require, "generated.phone_screen")' "$hypr" || fail "the configuration does not read the phone's rules on a reload"
grep -qF 'cmd = "$HOME/.local/bin/vivac-phone-screen auto"' "$hypr" || fail "the session does not start watching for the phone"
grep -q '"output": "!VIVAC-PHONE"' "$repo_root/render/waybar/config.in" || fail "the computer's bar would show on the phone too"
# The phone's bar reads as the computer's: the time and the weather in the
# middle, the workspaces and the window on the left.
python3 -c '
import json, sys
c = json.load(open(sys.argv[1]))
assert c["modules-center"] == ["clock", "custom/weather"], c["modules-center"]
# The widgets on the right are those of the computer bar, through include: one
# definition, hover and all. A shorter set, since the phone is half as wide:
# each one defined by the computer bar, none of its own.
assert c.get("include") == ["~/.config/waybar/config"], c.get("include")
right = c["modules-right"]
# Half as wide as the computer: on the right only the power button and one
# folded chip that unfolds the rest on hover or a tap, as the system drawer
# does on the computer.
assert right == ["cffi/hover", "group/phone-status", "custom/power"], right
fold = c["group/phone-status"]
assert "drawer" in fold and fold["modules"][0] == "custom/fold", fold
leaves = fold["modules"][1:]
assert "pulseaudio" in leaves and "network#wireless" in leaves, leaves
import re
template = open(sys.argv[2]).read()
for m in leaves + ["cffi/hover", "custom/power"]:
    assert re.search("\"" + re.escape(m) + "\": [{]", template), ("not defined by the computer bar", m)
    assert m not in c, ("defined again on the phone", m)
assert c["modules-left"] == ["group/workspaces"], c["modules-left"]
assert c["output"] == "VIVAC-PHONE"
# Its workspaces read 11 to 20, a continuation of 1 to 10 on the computer,
# each with the glyphs of its windows as on the computer: the same renderer, told
# it draws the set of the phone.
assert "hyprland/workspaces" not in c, "the built-in module shows no window icons"
buttons = ["custom/pws%d" % n for n in range(1, 11)]
assert c["group/workspaces"]["modules"] == buttons, c["group/workspaces"]
for n, name in enumerate(buttons, 1):
    b = c[name]
    assert b["exec"].endswith("ws-render.sh --phone %d" % n), b
    assert b.get("return-type") == "json" and "signal" in b and "interval" not in b, b
    assert b["on-click"].endswith("ws-go.sh --phone %d" % n), b
    assert b["on-click-right"].endswith("ws-windows.sh --phone %d" % n), b
assert "custom/weather" in c and "vivac-panel waybar forecast" in c["custom/weather"]["exec"], c.get("custom/weather")
' "$repo_root/dotfiles/waybar/.config/waybar/phone/config" "$repo_root/render/waybar/config.in" || fail "the phone's bar does not have the time and the weather in the middle"
# switch: from the viewer to Termux, and from anything else back to the
# viewer, whose open session is brought to the front (the same vnc:// it was
# opened with), not started again. No phone: nothing is sent.
: >"$calls"
SERIAL=PHONE1 FOCUS=com.gaurav.avnc "$tool" switch || fail "switch failed"
has 'adb -s PHONE1 shell am start -n com.termux/.app.TermuxActivity' "switch from the viewer did not open Termux"
: >"$calls"
SERIAL=PHONE1 FOCUS=com.termux "$tool" switch || fail "switch failed"
has 'adb -s PHONE1 shell am start -a android.intent.action.VIEW -d vnc://127.0.0.1:5900' "switch from Termux did not bring the viewer back"
! grep -q 'force-stop' "$calls" || fail "switch restarted the viewer"
: >"$calls"
SERIAL= "$tool" switch >/dev/null 2>&1 || true
! grep -q ' am start' "$calls" || fail "switch sent something with no phone"
echo "phone screen: its own monitor, workspaces 11-20 and bar, served over USB only, undone off or unplugged"
