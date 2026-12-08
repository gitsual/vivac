#!/usr/bin/env bash
set -Eeuo pipefail
# The computer's second set of workspaces (ws-set.sh). Alt+Tab swaps
# Super+number (and Super+Shift+number) between 1-10 and 11-20, the shown
# workspace for its twin and the bar's ten buttons for the other ten. The set
# is kept in a fragment the configuration reads after its own binds, so a
# reload keeps it. With the phone as a screen 11-20 are the phone's: the swap
# says so and does nothing; reset (the phone turning on) goes back to 1-10.
repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/hypr/.config/hypr/scripts/ws-set.sh"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-wsset.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
mkdir -p "$sandbox/bin" "$sandbox/run" "$sandbox/cfg/hypr/generated"
calls="$sandbox/calls"
cat >"$sandbox/bin/hyprctl" <<'FAKE'
#!/usr/bin/env bash
[[ "$*" == 'activeworkspace -j' ]] && { printf '{"id": %s}\n' "${ACTIVE:-3}"; exit 0; }
printf 'hyprctl %s\n' "$*" >>"$CALLS"
FAKE
for prog in pkill notify-send; do
	printf '#!/usr/bin/env bash\nprintf "%s %%s\\n" "$*" >>"$CALLS"\n' "$prog" >"$sandbox/bin/$prog"
done
chmod +x "$sandbox/bin"/*
export PATH="$sandbox/bin:$PATH" CALLS="$calls" XDG_RUNTIME_DIR="$sandbox/run" XDG_CONFIG_HOME="$sandbox/cfg"
export VIVAC_HYPR_IPC_MODE=lua I18N_DIR="$repo_root/i18n" LANG=en_US.UTF-8
fragment="$sandbox/cfg/hypr/generated/ws_set.lua"
has() { grep -qF -- "$1" "$calls" || fail "$2: $(cat "$calls")"; }

[[ "$("$tool" offset)" == 0 ]] || fail "the first set is not 1-10 to begin with"

# To 11-20: Super+number rebound (the old bind dropped first, or both would
# fire), kept for a reload, the shown workspace swapped for its twin, the bar told.
: >"$calls"
ACTIVE=3 "$tool" toggle || fail "toggle failed"
has 'hyprctl eval hl.unbind("SUPER + 1")' "Super+1 kept its bind to 1"
has 'hyprctl eval hl.bind("SUPER + 1", hl.dsp.focus({ workspace = 11 }))' "Super+1 does not go to 11"
has 'hyprctl eval hl.bind("SUPER + 0", hl.dsp.focus({ workspace = 20 }))' "Super+0 does not go to 20"
has 'hyprctl eval hl.bind("SUPER + SHIFT + 1", hl.dsp.window.move({ workspace = 11 }))' "Super+Shift+1 does not send to 11"
grep -qF 'hl.bind("SUPER + 1", hl.dsp.focus({ workspace = 11 }))' "$fragment" || fail "a reload would lose the second set"
has 'hyprctl dispatch hl.dsp.focus({ workspace = 13 })' "the computer did not swap 3 for 13"
has 'pkill -RTMIN+1 waybar' "the bar was not told"
[[ "$("$tool" offset)" == 10 ]] || fail "offset is not 10 on the second set"

# Back to 1-10.
: >"$calls"
ACTIVE=13 "$tool" toggle || fail "toggle back failed"
has 'hyprctl eval hl.bind("SUPER + 1", hl.dsp.focus({ workspace = 1 }))' "Super+1 does not go back to 1"
has 'hyprctl eval hl.bind("SUPER + SHIFT + 0", hl.dsp.window.move({ workspace = 10 }))' "Super+Shift+0 does not go back to 10"
[[ ! -e "$fragment" ]] || fail "the second set would come back on a reload"
has 'hyprctl dispatch hl.dsp.focus({ workspace = 3 })' "the computer did not swap 13 for 3"
[[ "$("$tool" offset)" == 0 ]] || fail "offset is not 0 on the first set"

# The phone as a screen: 11-20 are its own, the swap is refused out loud.
printf 'PHONE1\n' >"$sandbox/run/vivac-phone-screen.pid"
: >"$calls"
"$tool" toggle 2>/dev/null || true
! grep -q 'hyprctl' "$calls" || fail "the set swapped with the phone as a screen: $(cat "$calls")"
grep -q '^notify-send' "$calls" || fail "the refused swap said nothing"
rm -f "$sandbox/run/vivac-phone-screen.pid"

# reset: to 1-10 without moving the view (the phone is taking 11-20); a no-op
# when already there.
ACTIVE=3 "$tool" toggle >/dev/null
: >"$calls"
"$tool" reset || fail "reset failed"
[[ ! -e "$fragment" ]] || fail "reset kept the second set"
has 'hyprctl eval hl.bind("SUPER + 1", hl.dsp.focus({ workspace = 1 }))' "reset did not give Super+1 back"
! grep -q 'dispatch' "$calls" || fail "reset moved the view"
: >"$calls"
"$tool" reset || fail "reset on the first set failed"
[[ ! -s "$calls" ]] || fail "reset on the first set touched something: $(cat "$calls")"

# The bar: button N shows workspace N+offset, its click goes there.
render="$repo_root/dotfiles/waybar/.config/waybar/scripts/ws-render.sh"
printf '{"active": 13, "workspaces": [{"id": 13, "windows": []}]}\n' >"$sandbox/cache"
export WS_CACHE="$sandbox/cache" WS_ICONS="$repo_root/dotfiles/waybar/.config/waybar/workspace-icons.json"
ACTIVE=3 "$tool" toggle >/dev/null
out="$("$render" 3)"
jq -e '.class == "active" and (.text | contains("13"))' <<<"$out" >/dev/null || fail "button 3 does not show workspace 13 on the second set: $out"
: >"$calls"
"$repo_root/dotfiles/waybar/.config/waybar/scripts/ws-go.sh" 3 || fail "ws-go failed"
has 'hyprctl dispatch hl.dsp.focus({ workspace = 13 })' "a click on button 3 does not go to 13 on the second set"
# The phone's bar is always 11-20, whichever set the computer is on.
: >"$calls"
"$repo_root/dotfiles/waybar/.config/waybar/scripts/ws-go.sh" --phone 3 || fail "ws-go --phone failed"
has 'hyprctl dispatch hl.dsp.focus({ workspace = 13 })' "a click on the phone's button 3 does not go to 13"
"$repo_root/dotfiles/waybar/.config/waybar/scripts/ws-go.sh" --phone 11 2>/dev/null && fail "ws-go --phone accepted 11"
"$tool" reset >/dev/null
out="$("$render" 3)"
jq -e '.class != "active" and (.text | startswith("3"))' <<<"$out" >/dev/null || fail "button 3 does not show workspace 3 on the first set: $out"

# Two reminders right of the ten buttons, one glyph each, only the one that
# works now shown (an empty text hides it): the computer's (Alt+Tab) without the
# phone as a screen, the phone's (Super+Alt+Tab) with it. Hovered, a panel says
# what each key does.
pc() { "$tool" label pc; }
ph() { "$tool" label phone; }
out="$(pc)" || fail "label pc failed"
jq -e '.class == "first" and (.text | length) <= 2 and (.tooltip | contains("Alt+Tab") and contains("11") and (contains("Super+Alt+Tab") | not))' <<<"$out" >/dev/null ||
	fail "the computer's reminder on 1-10 is not one glyph teaching Alt+Tab alone: $out"
jq -e '.text == ""' <<<"$(ph)" >/dev/null || fail "the phone's reminder shows with no phone screen: $(ph)"
ACTIVE=3 "$tool" toggle >/dev/null
out="$(pc)"
jq -e '.class == "second" and (.tooltip | contains("Alt+Tab") and contains("1 "))' <<<"$out" >/dev/null ||
	fail "the computer's reminder on 11-20 does not say so: $out"
"$tool" reset >/dev/null
printf 'PHONE1\n' >"$sandbox/run/vivac-phone-screen.pid"
jq -e '.text == ""' <<<"$(pc)" >/dev/null || fail "Alt+Tab is offered while the phone holds 11-20: $(pc)"
out="$(ph)"
jq -e '.class == "phone" and (.text | length) <= 2 and (.tooltip | contains("Super+Alt+Tab") and contains("Super+Tab"))' <<<"$out" >/dev/null ||
	fail "the phone's reminder does not teach its keys: $out"
: >"$sandbox/run/vivac-phone-screen.swapped"
jq -e '.class == "swapped"' <<<"$(ph)" >/dev/null || fail "the phone's reminder ignores the swap: $(ph)"
rm -f "$sandbox/run/vivac-phone-screen.pid" "$sandbox/run/vivac-phone-screen.swapped"
bar="$repo_root/render/waybar/config.in"
grep -qF '"custom/ws10", "custom/wsset", "custom/wsswap"]' "$bar" || fail "the reminders are not right of the ten buttons"
grep -qF '"custom/wsset": {"exec": "$HOME/.config/hypr/scripts/ws-set.sh label pc", "return-type": "json", "signal": 1' "$bar" ||
	fail "the computer's reminder does not follow the set"
grep -qF '"custom/wsswap": {"exec": "$HOME/.config/hypr/scripts/ws-set.sh label phone", "return-type": "json", "signal": 1' "$bar" ||
	fail "the phone's reminder does not follow the swap"
grep -qF '#custom-wsset' "$repo_root/templates/waybar/.config/waybar/style.css.in" || fail "the reminders have no look of their own"
# The phone's own bar carries the phone's reminder too: it is the screen in front.
phone_bar="$repo_root/dotfiles/waybar/.config/waybar/phone/config"
grep -qF '"custom/pws10", "custom/wsswap"]' "$phone_bar" || fail "the phone's bar has no reminder"
grep -qF '"custom/wsswap": {"exec": "$HOME/.config/hypr/scripts/ws-set.sh label phone"' "$phone_bar" || fail "the phone's reminder on its bar does not follow the swap"
grep -qF '#custom-wsswap' "$repo_root/dotfiles/waybar/.config/waybar/phone/style.css" || fail "the phone's reminder has no look of its own"

# The key and the configuration.
hypr="$repo_root/templates/hypr/.config/hypr/hyprland.lua.in"
grep -qF 'hl.bind("ALT + Tab", hl.dsp.exec_cmd("$HOME/.config/hypr/scripts/ws-set.sh toggle"))' "$hypr" ||
	fail "Alt+Tab does not swap the set"
# Alt+number goes to 11-20 and Alt+Shift+number sends the window there,
# always, phone or not.
for n in 1 2 3 4 5 6 7 8 9 10; do
	grep -qF "hl.bind(\"ALT + $((n % 10))\", hl.dsp.focus({ workspace = $((10 + n)) }))" "$hypr" ||
		fail "Alt+$((n % 10)) does not go to $((10 + n))"
	grep -qF "hl.bind(\"ALT + SHIFT + $((n % 10))\", hl.dsp.window.move({ workspace = $((10 + n)) }))" "$hypr" ||
		fail "Alt+Shift+$((n % 10)) does not send the window to $((10 + n))"
done
binds="$(grep -n 'hl.bind("SUPER + 1",' "$hypr" | cut -d: -f1)"
loads="$(grep -n 'pcall(require, "generated.ws_set")' "$hypr" | cut -d: -f1)"
[[ -n "$loads" && "$loads" -gt "$binds" ]] || fail "the second set is not read after the binds it replaces"

echo "ws-set: Alt+Tab swaps 1-10 and 11-20 on the computer, bar and reload included; refused with the phone as a screen"
