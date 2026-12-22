#!/usr/bin/env bash
# Keep the bar up: start Waybar again when it dies, as windows/bin/vivac-bar-watch.ps1
# does for Zebar. Hyprland starts this instead of waybar itself.
#
# Every KEEP_INTERVAL seconds (3) it looks for a waybar of this user and starts
# one when there is none; the phone's own bar (vivac-phone-screen starts it with
# -c .../waybar/phone/config) is not the main bar and does not count; a bar started by hand or reloaded with SIGUSR2 is left
# alone. A bar that dies KEEP_MAX_RESTARTS times (5) in a row without ever being
# seen running is given up on for KEEP_BACKOFF rounds (100, about five minutes),
# with one notice, so a broken config does not flash the bar forever. One keeper
# per session: a second one steps aside (flock on KEEP_LOCK) after waiting
# KEEP_LOCK_WAIT seconds (10), because the keeper of a Hyprland that has just
# died may still be leaving.
#
# The keeper leaves with the Hyprland it was started by. One that stayed would
# start the next session's bar with the dead HYPRLAND_INSTANCE_SIGNATURE, and
# everything the bar runs through hyprctl would fail.
#
# The phone's bar is kept the same way, on its own count, but only while the
# phone is a screen: the state file of vivac-phone-screen exists (it is removed
# before the bar is stopped, so turning the mode off never races with this) and
# Hyprland has the VIVAC-PHONE monitor.
#
# For tests: WAYBAR_BIN, KEEP_KILL, KEEP_ROUNDS (stop after that many checks), KEEP_LOCK,
# PHONE_STATE, PHONE_BAR_CONFIG, PHONE_BAR_STYLE.
set -Eeuo pipefail

bin="${WAYBAR_BIN:-waybar}"
kill_bin="${KEEP_KILL:-kill}"
interval="${KEEP_INTERVAL:-3}"
max="${KEEP_MAX_RESTARTS:-5}"
backoff="${KEEP_BACKOFF:-100}"
rounds="${KEEP_ROUNDS:-0}"
lock_wait="${KEEP_LOCK_WAIT:-10}"
lock="${KEEP_LOCK:-${XDG_RUNTIME_DIR:-/tmp}/waybar-keep.lock}"
phone_state="${PHONE_STATE:-${XDG_RUNTIME_DIR:-/tmp}/vivac-phone-screen.pid}"
phone_config="${PHONE_BAR_CONFIG:-${XDG_CONFIG_HOME:-$HOME/.config}/waybar/phone/config}"
phone_style="${PHONE_BAR_STYLE:-${XDG_CONFIG_HOME:-$HOME/.config}/waybar/phone/style.css}"
phone_output=VIVAC-PHONE

self="$(readlink -f -- "${BASH_SOURCE[0]}")"
repo="${VIVAC_REPO:-$(cd -- "$(dirname -- "$self")/../../../../.." && pwd -P)}"
# shellcheck source=lib/i18n.sh
source "$repo/lib/i18n.sh"
language="${VIVAC_LANG:-${LANG:-en}}"
language="${language%%[._@]*}"
i18n_load "$language" "${I18N_DIR:-$repo/i18n}" 2>/dev/null || i18n_load en "${I18N_DIR:-$repo/i18n}" 2>/dev/null || true

# bars: this user's waybars, one "pid args" per line, in BARS. Returns 0 when
# pgrep answered (with bars or none) and 1 when it could not: missing or broken,
# as while pacman replaces procps-ng. "Could not ask" is never "no bar": on
# 2026-12-13 that started a bar every round, five in all.
bars() {
	local status=0
	BARS="$(pgrep -u "$(id -u)" -a -x waybar 2>/dev/null)" || status=$?
	((status <= 1))
}

# The main bar is any waybar of this user that is not the phone's. When there
# is more than one, the first stays and the others are stopped. Unknown counts
# as running, so nothing is started.
main_bar_runs() {
	local line found=0
	bars || return 0
	while IFS= read -r line; do
		[[ -n "$line" && "$line" != */waybar/phone/* && "$line" != *"-c $phone_config"* ]] || continue
		if ((found)); then
			"$kill_bin" "${line%% *}" 2>/dev/null || true
		fi
		found=1
	done <<<"$BARS"
	((found))
}

phone_bar_runs() {
	bars || return 0
	grep -qF -- "-c $phone_config" <<<"$BARS"
}

# The phone is a screen: its mode is on and the compositor has its monitor.
phone_wanted() {
	[[ -s "$phone_state" ]] || return 1
	grep -qF -- "Monitor $phone_output " <<<"$(hyprctl monitors 2>/dev/null)"
}

# keep NAME RUNS [ARGS...]: one check of one bar. NAME_restarts, NAME_quiet and
# NAME_told hold its count; RUNS says whether it is up; ARGS go to waybar.
keep() {
	local name="$1" runs="$2"
	shift 2
	local -n restarts_="${name}_restarts" quiet_="${name}_quiet" told_="${name}_told"
	if ((quiet_ > 0)); then
		((quiet_--)) || true
	elif "$runs"; then
		restarts_=0
	elif ((restarts_ >= max)); then
		if ((!told_)); then
			notify-send -u critical -a vivac "$(i18n_get bar.keep_title)" "$(i18n_format bar.keep_gave_up "$max")" || true
			told_=1
		fi
		restarts_=0 quiet_=$backoff
	else
		setsid -f "$bin" "$@" >/dev/null 2>&1 9>&- </dev/null || true
		((++restarts_))
	fi
}

# The pid of this session's Hyprland, from the first line of its lock file.
# Empty when it cannot be read: unknown counts as alive.
compositor=""
if [[ -n "${HYPRLAND_INSTANCE_SIGNATURE:-}" ]]; then
	read -r compositor 2>/dev/null <"${XDG_RUNTIME_DIR:-/tmp}/hypr/$HYPRLAND_INSTANCE_SIGNATURE/hyprland.lock" || true
fi
[[ "$compositor" =~ ^[0-9]+$ ]] || compositor=""

compositor_gone() {
	[[ -n "$compositor" ]] && ! kill -0 "$compositor" 2>/dev/null
}

exec 9>"$lock"
flock -w "$lock_wait" 9 || exit 0

# Read and written through the namerefs in keep(), which shellcheck cannot see.
# shellcheck disable=SC2034
main_restarts=0 main_quiet=0 main_told=0
# shellcheck disable=SC2034
phone_restarts=0 phone_quiet=0 phone_told=0
round=0
while :; do
	if ((rounds)); then
		((round++ < rounds)) || break
	fi
	if compositor_gone; then
		exit 0
	fi
	keep main main_bar_runs
	if phone_wanted; then
		keep phone phone_bar_runs -c "$phone_config" -s "$phone_style"
	else
		# shellcheck disable=SC2034  # used through keep()
		phone_restarts=0
	fi
	sleep "$interval" 9>&-
done
