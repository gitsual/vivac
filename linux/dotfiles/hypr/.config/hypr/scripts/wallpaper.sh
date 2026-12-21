#!/usr/bin/env bash
# Software-rendered wallpaper, suitable for real hardware and virtual GPUs.
#
# The wallpaper belongs to the theme, so this reads the same setting every
# other themed file is rendered from. Only the default is committed as a PNG;
# the rest are drawn on demand from templates/wallpaper/ the first time their
# theme is chosen, which keeps eight 4K images out of the repository without
# leaving seven themes with somebody else's background.
set -Eeuo pipefail

repo="${VIVAC_REPO:-$HOME/vivac}"
wallpapers="$HOME/.local/share/wallpapers"
settings="${XDG_CONFIG_HOME:-$HOME/.config}/vivac/settings"

# Previewing the catalogue fires one of these per keypress. They used to run
# unserialised -- each read the setting, rendered, and started swaybg on its
# own -- so the desktop ended up wearing whichever instance FINISHED last
# rather than the theme the user actually stopped on.
#
# Take a lock, then read the setting: an instance that queued here was started
# for a theme that has since been moved past, and re-reading makes every
# waiter converge on the theme that is current now instead of fighting.
lock="${XDG_RUNTIME_DIR:-/tmp}/vivac-wallpaper.lock"
exec 9>"$lock"
flock 9

theme=bad-romance
[[ -f "$settings" ]] && theme="$(sed -nE 's/^theme=(.+)$/\1/p' "$settings" | tail -1)"
[[ -n "$theme" ]] || theme=bad-romance

image="$wallpapers/$theme.png"
# A drawing used to be kept forever, because the condition was "the file is
# missing". So a palette that was retuned, or an ornament that was redrawn,
# never reached a desktop that had worn that theme once: it kept wearing an
# image the templates no longer produce, with nothing on screen to say so.
# Redraw when anything it is drawn from is newer than the drawing itself.
#
# The default is exempt: it is deployed as a stow symlink into the checkout,
# and regenerating it would write through that link into the repository. A
# committed render is check-theme-drift.sh's business, not this script's.
theme_file="$repo/data/themes/$theme.conf"
[[ "$theme" == bad-romance ]] && theme_file="$repo/data/theme.conf"
# A palette made from a picture (vivac-theme from-image) wears the picture
# itself, which sits beside it; there is nothing to draw.
picture=''
if [[ ! -f "$theme_file" && -f "$repo/lib/themes.sh" ]]; then
	# shellcheck source=/dev/null
	source "$repo/lib/kv.sh"
	# shellcheck source=/dev/null
	source "$repo/lib/settings.sh"
	# shellcheck source=/dev/null
	source "$repo/lib/themes.sh"
	if theme_file="$(SETTINGS_FILE="$settings" theme_file_for "$repo" "$theme")"; then
		picture="$(theme_wallpaper_for "$theme_file")" || picture=''
	fi
fi
stale=false
if [[ -n "$picture" ]]; then
	image="$picture"
elif [[ ! -f "$image" ]]; then
	stale=true
elif [[ ! -L "$image" ]] &&
	[[ -n "$(find "$repo/scripts/make-wallpaper.sh" "$theme_file" \
		"$repo/templates/wallpaper" -newer "$image" -print -quit 2>/dev/null)" ]]; then
	stale=true
fi
if $stale && [[ -x "$repo/scripts/make-wallpaper.sh" ]]; then
	"$repo/scripts/make-wallpaper.sh" --theme "$theme" --out "$wallpapers" >/dev/null 2>&1 || true
fi
# A theme with no drawing of its own is still a usable desktop; a missing file
# handed to swaybg is not.[[ -f "$image" ]] || image="$wallpapers/bad-romance.png"

# Replace only this session's swaybg. A nested Hyprland runs this script too,
# and a bare pkill took the outer session's wallpaper with it: closing the
# nested one left the outer desktop wearing Hyprland's default.
if [[ -n "${WAYLAND_DISPLAY:-}" ]]; then
	while IFS= read -r pid; do
		while IFS= read -r -d '' var; do
			if [[ "$var" == "WAYLAND_DISPLAY=$WAYLAND_DISPLAY" ]]; then
				kill "$pid" 2>/dev/null || true
				break
			fi
		done <"/proc/$pid/environ" 2>/dev/null || true
	done < <(pgrep -u "$UID" -x swaybg 2>/dev/null || true)
fi
# swaybg outlives this script, so it must not inherit the lock: a waiting
# instance would block on it for the rest of the session.
exec 9>&-
# While the phone is a screen (vivac-phone-screen) its monitor is left out: the
# phone draws its own wallpaper behind that monitor's windows.
if [[ -e "${XDG_RUNTIME_DIR:-/tmp}/vivac-phone-screen.nowall" ]] && command -v hyprctl >/dev/null && command -v jq >/dev/null; then
	args=()
	while IFS= read -r out; do
		[[ -n "$out" ]] && args+=(-o "$out" -i "$image" -m fill)
	done < <(hyprctl monitors -j 2>/dev/null | jq -r '.[] | select(.name != "VIVAC-PHONE") | .name')
	((${#args[@]})) && exec swaybg "${args[@]}"
fi
exec swaybg -i "$image" -m fill
