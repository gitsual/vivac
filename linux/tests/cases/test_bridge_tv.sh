#!/usr/bin/env bash
# shellcheck disable=SC2016
set -Eeuo pipefail

# The TV through vivac-tv, against a fake Samsung TV (tests/fixtures/fake-tv.py):
# `status` for on, standby and unreachable gives only what the TV said (volume,
# mute and the app in front when on, nothing invented otherwise); the bar's
# line has its class per state and hides when the TV is unreachable and was
# never paired; keys go as the exact frame the real remote channel takes, over
# a channel opened as the remote called "vivac" with the saved token (plain,
# and over TLS when openssl is there); `on` with the TV unreachable sends
# Wake-on-LAN and the box's CEC wake-up and nothing to the TV; `off` and volume
# send their keys; `pair` keeps the token the TV gives, readable by its owner.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-tv"
fake="$repo_root/tests/fixtures/fake-tv.py"

fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-tv.XXXXXX")"
pids=()
cleanup() {
	((${#pids[@]} == 0)) || kill "${pids[@]}" 2>/dev/null || true
	rm -rf -- "$sandbox"
}
trap cleanup EXIT
mkdir -p "$sandbox/bin" "$sandbox/cfg"

state="$sandbox/state.json"
log="$sandbox/log"
: >"$log"
set_state() { printf '%s\n' "$1" >"$state"; }
set_state '{"power":"on","volume":30,"mute":0,"visible":"3201907018807","token":"newtoken"}'

start_fake() { # start_fake PORTFILE [CERT KEY]
	/usr/bin/python3 -I "$fake" "$1" "$log" "$state" "${@:2}" &
	pids+=("$!")
	for _ in $(seq 100); do [[ -s "$1" ]] && return 0; sleep 0.05; done
	fail 'the fake TV did not start'
}
start_fake "$sandbox/port"
port="$(<"$sandbox/port")"

# adb: written down, the box answers.
printf '#!/usr/bin/env bash\nprintf "adb %%s\\n" "$*" >>"%s/adb.log"\n' "$sandbox" >"$sandbox/bin/adb"
chmod +x "$sandbox/bin/adb"

printf 'secret-token' >"$sandbox/token"
chmod 600 "$sandbox/token"
export VIVAC_TV_HOST=127.0.0.1 VIVAC_TV_HTTP_PORT="$port" VIVAC_TV_WSS_PORT="$port" VIVAC_TV_UPNP_PORT="$port"
export VIVAC_TV_TLS=0 VIVAC_TV_TOKEN="$sandbox/token" VIVAC_TV_ADB="$sandbox/bin/adb" VIVAC_TV_TIMEOUT=2
export VIVAC_TV_WOL_ADDR=127.0.0.1 VIVAC_LANG=en VIVAC_TV_APPS=111299001912,3201907018807,999
tv() { /usr/bin/python3 -I "$tool" "$@"; }
field() { /usr/bin/python3 -I -c 'import json,sys; v=json.load(sys.stdin)
for k in sys.argv[1].split("."): v=v[k] if v is not None else None
print(json.dumps(v))' "$1"; }

# --- status: on
out="$(tv status)"
[[ "$(field power <<<"$out")" == '"on"' ]] || fail "on: power: $out"
[[ "$(field name <<<"$out")" == '"65\" Neo QLED"' ]] || fail "name is unescaped: $out"
[[ "$(field volume <<<"$out")" == 30 ]] || fail "volume: $out"
[[ "$(field muted <<<"$out")" == false ]] || fail "muted: $out"
[[ "$(field app.name <<<"$out")" == '"Netflix"' ]] || fail "app in front: $out"
[[ "$(field apps <<<"$out")" == *YouTube*Netflix* ]] || [[ "$(field apps <<<"$out")" == *Netflix* ]] || fail "apps: $out"
[[ "$(field apps <<<"$out")" != *999* ]] || fail "an app the TV does not have is listed: $out"
[[ "$(field paired <<<"$out")" == true ]] || fail "paired: $out"
[[ "$(field resolution <<<"$out")" == '"3840x2160"' ]] || fail "resolution: $out"

set_state '{"power":"on","volume":12,"mute":1,"visible":""}'
out="$(tv status)"
[[ "$(field muted <<<"$out")" == true ]] || fail "muted on: $out"
[[ "$(field app <<<"$out")" == null ]] || fail "no app in front must be null: $out"

# --- status: standby (no volume, no apps: the TV does not answer for them)
set_state '{"power":"standby","volume":30,"mute":0,"visible":""}'
out="$(tv status)"
[[ "$(field power <<<"$out")" == '"standby"' ]] || fail "standby: $out"
[[ "$(field volume <<<"$out")" == null && "$(field apps <<<"$out")" == '[]' ]] || fail "standby shows nothing invented: $out"

# --- waybar line per state
line="$(tv waybar)"
[[ "$(field class <<<"$line")" == '"standby"' ]] || fail "bar standby: $line"
set_state '{"power":"on","volume":30,"mute":0,"visible":"3201907018807"}'
line="$(tv waybar)"
[[ "$(field class <<<"$line")" == '"on"' && "$(field text <<<"$line")" == *'30%'* ]] || fail "bar on: $line"
[[ "$(field tooltip <<<"$line")" == *Netflix* ]] || fail "bar tooltip: $line"
set_state '{"power":"on","volume":30,"mute":1,"visible":""}'
line="$(tv waybar)"
[[ "$(field class <<<"$line")" == '"muted"' && "$(field text <<<"$line")" != *'30%'* ]] || fail "bar muted: $line"

# --- unreachable: a closed port
dead="$(/usr/bin/python3 -I -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
dead_tv() { VIVAC_TV_HTTP_PORT="$dead" VIVAC_TV_UPNP_PORT="$dead" VIVAC_TV_WSS_PORT="$dead" /usr/bin/python3 -I "$tool" "$@"; }
out="$(dead_tv status)"
[[ "$(field power <<<"$out")" == '"off"' && "$(field name <<<"$out")" == null ]] || fail "off: $out"
line="$(dead_tv waybar)"
[[ "$(field class <<<"$line")" == '"off"' ]] || fail "bar off (paired): $line"
line="$(VIVAC_TV_TOKEN="$sandbox/none" dead_tv waybar)"
[[ "$(field class <<<"$line")" == '"absent"' && "$(field text <<<"$line")" == '""' ]] || fail "bar hidden (never paired, unreachable): $line"

# --- keys: the exact frame, the name "vivac" and the saved token
: >"$log"
tv key KEY_VOLUP VOLDOWN
rg -q '^WS /api/v2/channels/samsung.remote.control\?name=dml2YWM=&token=secret-token$' "$log" || fail "the remote channel was not opened as vivac with the token: $(<"$log")"
[[ "$(rg '^FRAME ' "$log" | head -1)" == 'FRAME {"method": "ms.remote.control", "params": {"Cmd": "Click", "DataOfCmd": "KEY_VOLUP", "Option": "false", "TypeOfRemote": "SendRemoteKey"}}' ]] || fail "frame: $(<"$log")"
rg -q 'DataOfCmd": "KEY_VOLDOWN"' "$log" || fail "second key of the session: $(<"$log")"
tv key "not a key" 2>/dev/null && fail 'a bad key name was sent'
: >"$log"
tv volume mute
rg -q 'KEY_MUTE' "$log" || fail 'volume mute'
: >"$log"
tv off
rg -q 'KEY_POWER' "$log" || fail 'off sends KEY_POWER while on'
: >"$log"
set_state '{"power":"standby","volume":30,"mute":0,"visible":""}'
tv off
rg -q 'KEY_POWER' "$log" && fail 'off in standby must send nothing'
tv key KEY_HOME
: >"$log"
tv app 111299001912
rg -q '^POST /api/v2/applications/111299001912$' "$log" || fail 'app launch'
tv app '../x' 2>/dev/null && fail 'a bad app id was accepted'

# --- TLS (the TV's own, self-signed) when openssl is here
if command -v openssl >/dev/null; then
	openssl req -x509 -newkey rsa:2048 -nodes -keyout "$sandbox/k.pem" -out "$sandbox/c.pem" -subj /CN=tv -days 1 2>/dev/null
	start_fake "$sandbox/tlsport" "$sandbox/c.pem" "$sandbox/k.pem"
	: >"$log"
	VIVAC_TV_TLS=1 VIVAC_TV_WSS_PORT="$(<"$sandbox/tlsport")" tv key KEY_HOME
	rg -q 'KEY_HOME' "$log" || fail "key over TLS: $(<"$log")"
fi

# --- on: reachable standby goes through the remote; unreachable goes by WoL + the box
: >"$log"
tv on
rg -q 'KEY_POWER' "$log" || fail 'on in standby goes through the remote'
[[ ! -e "$sandbox/adb.log" ]] || fail 'the box was woken with the TV reachable'
/usr/bin/python3 -I - "$sandbox" "$dead" "$tool" <<'PY' || fail 'on with the TV unreachable'
import os, socket, subprocess, sys
sandbox, dead, tool = sys.argv[1:]
rx = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
rx.bind(("127.0.0.1", 0)); rx.settimeout(5)
env = dict(os.environ, VIVAC_TV_HTTP_PORT=dead, VIVAC_TV_WSS_PORT=dead, VIVAC_TV_UPNP_PORT=dead,
           VIVAC_TV_WOL_PORT=str(rx.getsockname()[1]))
r = subprocess.run(["/usr/bin/python3", "-I", tool, "on"], env=env, capture_output=True, text=True)
assert r.returncode == 0, r
pkt = rx.recv(200)
assert pkt == b"\xff" * 6 + bytes.fromhex("CC20AC389B57") * 16, pkt
assert open(sandbox + "/adb.log").read().strip() == "adb -s 192.168.1.104:5555 shell input keyevent KEYCODE_WAKEUP"
PY

: >"$log"
set_state '{"power":"on","volume":30,"mute":0,"visible":""}'
tv toggle >/dev/null
rg -q 'KEY_POWER' "$log" || fail 'toggle with the TV on turns it off'

# --- pair: the token the TV gives is kept, for its owner only
: >"$log"
rm -f "$sandbox/token"
set_state '{"power":"on","volume":30,"mute":0,"visible":"","token":"newtoken"}'
tv pair >/dev/null
[[ "$(<"$sandbox/token")" == newtoken ]] || fail 'pair did not keep the token'
[[ "$(stat -c %a "$sandbox/token")" == 600 ]] || fail 'the token file is not private'
rg -q '^WS /api/v2/channels/samsung.remote.control\?name=dml2YWM=$' "$log" || fail "pair opened the channel as vivac without a token: $(<"$log")"
