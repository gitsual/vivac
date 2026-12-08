#!/usr/bin/env bash
set -Eeuo pipefail
# vivac-panel's resident process: loading GTK costs over half a second of
# every launch, so one process loads it once (--serve) and each launch is a
# fork of it. A launch through it must be the launch it would have been: the
# launcher's own arguments and environment. When the code changes the server
# steps down and the next launches use the new code; with no server, or with
# VIVAC_PANEL_SERVER=off, the launch runs in its own process as before.
repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
fail() { printf '%s\n' "$1" >&2; exit 1; }
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-srv.XXXXXX")"
trap '[[ -f "$sandbox/run/vivac-panel.pid" ]] && kill "$(<"$sandbox/run/vivac-panel.pid")" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/repo/lib/vivacpanel" "$sandbox/run"
: >"$sandbox/repo/lib/vivacpanel/__init__.py"
cat >"$sandbox/repo/lib/vivacpanel/sound.py" <<'PY'
import os
def main(*args):
    with open(os.environ["OUT"], "a") as f:
        f.write(f"v1 pid={os.getpid()} ppid={os.getppid()} args={','.join(args)} mark={os.environ.get('MARK', '')}\n")
    return 0
PY
export VIVAC_REPO="$sandbox/repo" XDG_RUNTIME_DIR="$sandbox/run" OUT="$sandbox/out"
panel="$repo_root/dotfiles/ricer/.local/bin/vivac-panel"
wait_for() { for _ in $(seq 1 100); do eval "$1" && return 0; sleep 0.05; done; return 1; }
lines() { [[ -f "$OUT" ]] && wc -l <"$OUT" || echo 0; }

VIVAC_PANEL_SERVER=off /usr/bin/python3 "$panel" sound a
[[ "$(lines)" -eq 1 ]] || fail "off: the launch runs in its own process"
[[ ! -S "$sandbox/run/vivac-panel.sock" ]] || fail "off: no server is started"

/usr/bin/python3 "$panel" --serve &
wait_for '[[ -S "$sandbox/run/vivac-panel.sock" ]]' || fail "the server never listened"
server="$(<"$sandbox/run/vivac-panel.pid")"
MARK=mine /usr/bin/python3 "$panel" sound b c
wait_for '[[ "$(lines)" -eq 2 ]]' || fail "the launch through the server never ran"
rg -q "^v1 pid=[0-9]+ ppid=$server args=b,c mark=mine$" "$OUT" || fail "a fork of the server, with the launcher's arguments and environment: $(tail -1 "$OUT")"
[[ "$(awk '/^Threads:/{print $2}' "/proc/$server/status")" -eq 1 ]] || fail "the server must stay single-threaded: a fork copies one thread only"

sd 'v1 pid' 'v2 pid' "$sandbox/repo/lib/vivacpanel/sound.py"
/usr/bin/python3 "$panel" sound d
wait_for '[[ "$(lines)" -eq 3 ]]' || fail "the launch after a code change never ran"
rg -q '^v2 .* args=d ' "$OUT" || fail "stale code after a change: $(tail -1 "$OUT")"
wait_for '! kill -0 "$server" 2>/dev/null' || fail "the old server did not step down"
wait_for '[[ -S "$sandbox/run/vivac-panel.sock" ]]' || fail "no new server came up for the next launches"
/usr/bin/python3 "$panel" sound e
wait_for '[[ "$(lines)" -eq 4 ]]' || fail "the new server did not serve"
rg -q '^v2 .* args=e ' "$OUT" || fail "new server, new code: $(tail -1 "$OUT")"
echo ok
