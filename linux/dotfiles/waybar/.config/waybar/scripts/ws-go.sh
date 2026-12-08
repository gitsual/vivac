#!/usr/bin/env bash
# What a click on the bar's button N does: go to workspace N, or N+10 while
# the computer is on its second set (hypr/scripts/ws-set.sh).
#
#   ws-go.sh N           N in 1..10
#   ws-go.sh --phone N   button N of the phone's bar: workspace 10+N
set -Eeuo pipefail

self="$(readlink -f -- "${BASH_SOURCE[0]}")"
hypr_scripts="${WS_HYPR_SCRIPTS:-$(dirname -- "$self")/../../../../hypr/.config/hypr/scripts}"

phone=0
[[ "${1:-}" == --phone ]] && { phone=1; shift; }
n="${1:-}"
[[ "$n" =~ ^([1-9]|10)$ ]] || {
	printf 'ws-go: workspace must be 1..10, got %s\n' "$n" >&2
	exit 2
}
# The phone's bar (--phone) is 11..20, or 1..10 while the phone traded its set
# with the computer (vivac-phone-screen swap; ws-set.sh offset knows it too).
if ((phone)); then
	offset=10
	[[ -e "${XDG_RUNTIME_DIR:-/tmp}/vivac-phone-screen.swapped" ]] && offset=0
else
	offset="$("$hypr_scripts/ws-set.sh" offset 2>/dev/null)" || offset=0
fi
exec "$hypr_scripts/dispatch.sh" workspace "$((n + offset))"
