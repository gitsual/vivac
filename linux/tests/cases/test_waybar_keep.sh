#!/usr/bin/env bash
# shellcheck disable=SC2016
set -Eeuo pipefail

# waybar-keep.sh: the bar comes back when it dies (windows/bin/vivac-bar-watch.ps1
# on this side): nothing is started while a bar runs, one is started when none
# does (the phone's own bar, waybar -c .../waybar/phone/config, is not the main
# bar and does not count), a bar that keeps dying is given up on for a while with one notice, and
# a second keeper steps aside, and a keeper leaves with its own Hyprland so the
# one of the next Hyprland takes over.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/waybar/.config/waybar/scripts/waybar-keep.sh"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/waybar-keep.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin"
# The fake pgrep lists the bars in $SANDBOX/running, one "pid args" per line.
cat >"$sandbox/bin/pgrep" <<'FAKE'
#!/usr/bin/env bash
[[ -s "$SANDBOX/running" ]] || exit 1
[[ " $* " == *" -a "* ]] && cat "$SANDBOX/running"
exit 0
FAKE
cat >"$sandbox/bin/fakebar" <<'FAKE'
#!/usr/bin/env bash
sleep 0.3
echo "start $*" >>"$SANDBOX/starts"
FAKE
cat >"$sandbox/bin/notify-send" <<'FAKE'
#!/usr/bin/env bash
echo "$*" >>"$SANDBOX/notices"
FAKE
chmod +x "$sandbox/bin/"*
# The keeper starts the bar detached (setsid -f) and returns at once: wait for
# every bar it started before counting. /usr/bin/pgrep, not the fake above.
settle() {
	local tries=50
	while /usr/bin/pgrep -f "$sandbox/bin/fakebar" >/dev/null && ((tries-- > 0)); do sleep 0.1; done
}
export PATH="$sandbox/bin:$PATH" SANDBOX="$sandbox" WAYBAR_BIN="$sandbox/bin/fakebar" \
	KEEP_LOCK="$sandbox/lock" KEEP_INTERVAL=0 KEEP_LOCK_WAIT=0 KEEP_STATE="$sandbox/state" \
	PHONE_STATE="$sandbox/phone.pid" PHONE_BAR_CONFIG="$sandbox/phone/config" PHONE_BAR_STYLE="$sandbox/phone/style.css"

echo '100 waybar' >"$sandbox/running"
KEEP_ROUNDS=3 "$tool"
settle
[[ ! -e "$sandbox/starts" ]] || fail "started a bar while one runs"

echo "200 waybar -c $HOME/.config/waybar/phone/config -s $HOME/.config/waybar/phone/style.css" >"$sandbox/running"
KEEP_ROUNDS=1 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -eq 1 ]] || fail "the phone's bar was taken for the main bar"

: >"$sandbox/starts"
rm "$sandbox/running"
KEEP_ROUNDS=1 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -eq 1 ]] || fail "no bar started when none ran"

# A bar the keeper started must not keep the keeper's lock: once the keeper is
# gone, the next one has to be able to take it while the bar still runs.
: >"$sandbox/starts"
KEEP_ROUNDS=1 "$tool"
flock -n "$sandbox/lock" true || fail "the bar it started holds the keeper's lock"
settle

: >"$sandbox/starts"
KEEP_ROUNDS=12 KEEP_MAX_RESTARTS=5 KEEP_BACKOFF=100 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -le 6 ]] || fail "a dying bar was restarted without end: $(wc -l <"$sandbox/starts")"
[[ "$(wc -l <"$sandbox/notices")" -eq 1 ]] || fail "expected one notice when giving up"

# The phone's bar is kept too, but only while the phone is a screen: the state
# file of vivac-phone-screen exists and Hyprland has the VIVAC-PHONE monitor.
cat >"$sandbox/bin/hyprctl" <<'FAKE'
#!/usr/bin/env bash
cat "$SANDBOX/monitors" 2>/dev/null
FAKE
chmod +x "$sandbox/bin/hyprctl"
main_bar='100 waybar'
phone_bar="200 waybar -c $sandbox/phone/config -s $sandbox/phone/style.css"
phone_monitor=$'Monitor HDMI-A-1 (ID 0):\nMonitor VIVAC-PHONE (ID 1):'

echo "$main_bar" >"$sandbox/running"
printf '%s\n' "$phone_monitor" >"$sandbox/monitors"
echo 42 >"$sandbox/phone.pid"
: >"$sandbox/starts"
KEEP_ROUNDS=1 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -eq 1 ]] || fail "the phone's bar was not started again while the phone is a screen"
grep -q -- "-c $sandbox/phone/config -s $sandbox/phone/style.css" "$sandbox/starts" || fail "the phone's bar was started without its own config: $(cat "$sandbox/starts")"

printf '%s\n%s\n' "$main_bar" "$phone_bar" >"$sandbox/running"
: >"$sandbox/starts"
KEEP_ROUNDS=2 "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "a second phone bar was started while one runs"

echo "$main_bar" >"$sandbox/running"
rm "$sandbox/phone.pid"
: >"$sandbox/starts"
KEEP_ROUNDS=2 "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "the phone's bar came back after the phone mode ended"

echo 42 >"$sandbox/phone.pid"
echo 'Monitor HDMI-A-1 (ID 0):' >"$sandbox/monitors"
KEEP_ROUNDS=2 "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "the phone's bar was started without the phone's monitor"
rm "$sandbox/phone.pid"

# pgrep that cannot answer (missing or broken while pacman replaces procps-ng)
# is not "no bar": nothing is started. On 2026-12-13 that started five bars.
echo "$main_bar" >"$sandbox/running"
mv "$sandbox/bin/pgrep" "$sandbox/pgrep.ok"
printf '#!/usr/bin/env bash\nexit 3\n' >"$sandbox/bin/pgrep"
chmod +x "$sandbox/bin/pgrep"
: >"$sandbox/starts"
KEEP_ROUNDS=6 "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "a bar was started while pgrep could not answer: $(wc -l <"$sandbox/starts")"
mv "$sandbox/pgrep.ok" "$sandbox/bin/pgrep"

# More than one main bar: the first one stays, the others are stopped; the
# phone's bar is never touched.
cat >"$sandbox/bin/fakekill" <<'FAKE'
#!/usr/bin/env bash
echo "$*" >>"$SANDBOX/kills"
FAKE
chmod +x "$sandbox/bin/fakekill"
printf '%s\n%s\n%s\n%s\n' "$main_bar" "$phone_bar" '300 waybar' '301 waybar' >"$sandbox/running"
: >"$sandbox/starts"
KEEP_ROUNDS=1 KEEP_KILL="$sandbox/bin/fakekill" "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "a bar was started while several ran"
[[ "$(cat "$sandbox/kills" 2>/dev/null)" == $'300\n301' ]] || fail "extra main bars not stopped as expected: $(cat "$sandbox/kills" 2>/dev/null)"

# A keeper that outlives its Hyprland would start bars with a dead
# HYPRLAND_INSTANCE_SIGNATURE (2026-12-21): it leaves, and starts nothing.
rm "$sandbox/running"
mkdir -p "$sandbox/run/hypr/sig"
sleep 60 &
compositor=$!
echo "$compositor" >"$sandbox/run/hypr/sig/hyprland.lock"
: >"$sandbox/starts"
XDG_RUNTIME_DIR="$sandbox/run" HYPRLAND_INSTANCE_SIGNATURE=sig KEEP_ROUNDS=1 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -eq 1 ]] || fail "no bar started while its Hyprland runs"

# The next Hyprland's keeper arrives before the old one has left: it waits for
# the lock instead of stepping aside, and the old one's sleep does not hold it.
echo '100 waybar' >"$sandbox/running"
: >"$sandbox/starts"
XDG_RUNTIME_DIR="$sandbox/run" HYPRLAND_INSTANCE_SIGNATURE=sig KEEP_INTERVAL=1 KEEP_ROUNDS=15 "$tool" &
old_keeper=$!
sleep 0.4
kill "$compositor"
wait "$compositor" 2>/dev/null || true
rm "$sandbox/running"
KEEP_LOCK_WAIT=10 KEEP_ROUNDS=1 "$tool"
settle
[[ "$(wc -l <"$sandbox/starts")" -eq 1 ]] || fail "expected one bar, from the new keeper: $(wc -l <"$sandbox/starts")"
if kill -0 "$old_keeper" 2>/dev/null; then fail "the keeper outlived its Hyprland"; fi
wait "$old_keeper" || fail "the keeper did not leave cleanly"

exec 9>"$sandbox/lock"
flock -n 9
: >"$sandbox/starts"
KEEP_ROUNDS=2 "$tool"
settle
[[ ! -s "$sandbox/starts" ]] || fail "a second keeper did not step aside"
printf 'ok: waybar-keep\n'
