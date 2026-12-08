#!/usr/bin/env bash
# What a click on the bar's button N does: go to workspace N, or N+10 while
# the computer is on its second set (hypr/scripts/ws-set.sh).
#
#   ws-go.sh N   N in 1..10
set -Eeuo pipefail

self="$(readlink -f -- "${BASH_SOURCE[0]}")"
hypr_scripts="${WS_HYPR_SCRIPTS:-$(dirname -- "$self")/../../../../hypr/.config/hypr/scripts}"

n="${1:-}"
[[ "$n" =~ ^([1-9]|10)$ ]] || {
	printf 'ws-go: workspace must be 1..10, got %s\n' "$n" >&2
	exit 2
}
offset="$("$hypr_scripts/ws-set.sh" offset 2>/dev/null)" || offset=0
exec "$hypr_scripts/dispatch.sh" workspace "$((n + offset))"
