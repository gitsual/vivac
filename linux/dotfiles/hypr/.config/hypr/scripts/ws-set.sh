#!/usr/bin/env bash
# The computer's second set of workspaces, 11-20.
#
#   ws-set.sh toggle   swap the set: Super+number (and Super+Shift+number)
#                      reach 11-20 instead of 1-10, or back; the workspace
#                      shown swaps for its twin (3 <-> 13) and the bar's ten
#                      buttons show the other ten
#   ws-set.sh reset    back to 1-10, the view left where it is (the phone
#                      turning into a screen takes 11-20 for itself)
#   ws-set.sh offset   0 on 1-10, 10 on 11-20 (the bar's scripts ask)
#   ws-set.sh label pc|phone
#                      the bar's two reminders right of the ten buttons (JSON
#                      for custom/wsset and custom/wsswap): only the one whose
#                      keys work now shows, its panel says what each key does
#
# The set is the fragment generated/ws_set.lua: there, it is 11-20, and the
# configuration reads it after its own binds, so a reload keeps it. With the
# phone as a screen (vivac-phone-screen) 11-20 are the phone's, under
# Alt+number: the swap is refused out loud.
set -Eeuo pipefail

self="$(readlink -f -- "${BASH_SOURCE[0]}")"
repo_root="${VIVAC_REPO:-$(cd -- "$(dirname -- "$self")/../../../../.." && pwd -P)}"
# shellcheck source=lib/kv.sh
source "$repo_root/lib/kv.sh"
# shellcheck source=lib/i18n.sh
source "$repo_root/lib/i18n.sh"
# shellcheck source=lib/hypr-ipc.sh
source "$repo_root/lib/hypr-ipc.sh"
i18n_load "$(i18n_session_language)" "${I18N_DIR:-$repo_root/i18n}" 2>/dev/null || true

fragment="${XDG_CONFIG_HOME:-$HOME/.config}/hypr/generated/ws_set.lua"
phone="${XDG_RUNTIME_DIR:-/tmp}/vivac-phone-screen.pid"

swapped="${XDG_RUNTIME_DIR:-/tmp}/vivac-phone-screen.swapped"

# offset — what the computer's bar adds to its buttons: 10 on the second set,
# or while the phone traded its 11-20 for the computer's 1-10.
offset() { if [[ -f "$fragment" || -e "$swapped" ]]; then echo 10; else echo 0; fi; }

# binds OFFSET — Super+number to OFFSET+number, Super+Shift+number to send the
# window there; each old bind dropped first, or both would fire.
binds() {
	local n key
	for n in 1 2 3 4 5 6 7 8 9 10; do
		key=$((n % 10))
		printf 'hl.unbind("SUPER + %s")\n' "$key"
		printf 'hl.bind("SUPER + %s", hl.dsp.focus({ workspace = %s }))\n' "$key" "$(($1 + n))"
		printf 'hl.unbind("SUPER + SHIFT + %s")\n' "$key"
		printf 'hl.bind("SUPER + SHIFT + %s", hl.dsp.window.move({ workspace = %s }))\n' "$key" "$(($1 + n))"
	done
}

# use OFFSET — Hyprland, the fragment and the bar on that set.
use() {
	local line
	while IFS= read -r line; do
		hyprctl eval "$line" >/dev/null 2>&1 || true
	done < <(binds "$1")
	if (($1 == 10)); then
		mkdir -p -- "$(dirname -- "$fragment")"
		{
			printf '%s\n' '-- Written by ws-set.sh while the computer is on its second set (11-20).'
			binds 10
		} >"$fragment.tmp"
		mv -f -- "$fragment.tmp" "$fragment"
	else
		rm -f -- "$fragment"
	fi
	pkill -RTMIN+1 waybar 2>/dev/null || true
}

# label pc|phone — one of the bar's two reminders, one glyph each (JSON for
# custom/wsset and custom/wsswap). Only the one whose keys work now shows: the
# computer's (Alt+Tab) without the phone as a screen, the phone's
# (Super+Alt+Tab) with it; the other's text is empty, which hides it. Hovered,
# the tooltip is a small panel: a title, where each set is, what each key does.
label() {
	local which="$1" class glyph title lines=()
	t() { i18n_get "$1" || true; }
	if [[ "$which" == phone ]]; then
		[[ -s "$phone" ]] || { printf '{"text": "", "class": "hidden"}\n'; return 0; }
		glyph="󰓡" title="$(t ws_set.tip_phone_title)"
		if [[ -e "$swapped" ]]; then
			class=swapped
			lines=("$(t ws_set.tip_phone_now_swapped)" "" "<b>Super+Alt+Tab</b>  $(t ws_set.tip_phone_swap_back)")
		else
			class=phone
			lines=("$(t ws_set.tip_phone_now)" "" "<b>Super+Alt+Tab</b>  $(t ws_set.tip_phone_swap)")
		fi
		lines+=("<b>Super+Tab</b>  $(t ws_set.tip_phone_viewer)" "<b>Alt+$(t ws_set.tip_number)</b>  $(t ws_set.tip_alt)")
	else
		[[ -s "$phone" ]] && { printf '{"text": "", "class": "hidden"}\n'; return 0; }
		glyph="󰌒" title="$(t ws_set.tip_pc_title)"
		if (($(offset) == 0)); then
			class=first
			lines=("$(t ws_set.tip_pc_now_first)" "" "<b>Alt+Tab</b>  $(t ws_set.tip_pc_to_second)")
		else
			class=second
			lines=("$(t ws_set.tip_pc_now_second)" "" "<b>Alt+Tab</b>  $(t ws_set.tip_pc_to_first)")
		fi
		lines+=("<b>Alt+$(t ws_set.tip_number)</b>  $(t ws_set.tip_alt)")
	fi
	lines+=("" "<small>$(t ws_set.tip_click)</small>")
	jq -cn --arg text "$glyph" --arg class "$class" --arg title "$title" '{text: $text, class: $class,
		tooltip: ("<b>" + $title + "</b>\n" + ($ARGS.positional | join("\n")))}' --args "${lines[@]}"
}

case "${1:-}" in
offset) offset ;;
label) label "${2:-pc}" ;;
toggle)
	if [[ -s "$phone" ]]; then
		notify-send --app-name=vivac -- "$(i18n_get ws_set.title)" "$(i18n_get ws_set.on_phone)" 2>/dev/null || true
		exit 0
	fi
	shown="$(hyprctl activeworkspace -j 2>/dev/null | jq -r '.id // empty')" || shown=""
	if (($(offset) == 0)); then
		use 10
		[[ "$shown" =~ ^([1-9]|10)$ ]] && hypr_dispatch workspace "$((shown + 10))" >/dev/null 2>&1
	else
		use 0
		[[ "$shown" =~ ^(1[1-9]|20)$ ]] && hypr_dispatch workspace "$((shown - 10))" >/dev/null 2>&1
	fi
	true
	;;
reset)
	(($(offset) == 0)) || use 0
	;;
*)
	printf 'usage: ws-set.sh toggle | reset | offset | label pc|phone\n' >&2
	exit 2
	;;
esac
