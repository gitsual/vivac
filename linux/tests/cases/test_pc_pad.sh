#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The phone as the computer's touchpad and keyboard (vivac-pc-pad), against
# fake adb and wtype, with the uinput device replaced by a text sink. It
# listens on the addresses it is told, speaks the VIVAC-PAD 1 line protocol
# behind a token, turns lines into input events, and for every phone plugged
# in sets the adb reverse and sends the pairing broadcast once.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-pc-pad"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-pad.XXXXXX")"
server=""
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin"
cat >"$sandbox/bin/adb" <<'FAKE'
#!/usr/bin/env bash
if [[ "$*" == devices ]]; then printf 'List of devices attached\nPHONE1\tdevice\nGHOST2\toffline\n'; exit 0; fi
printf 'adb %s\n' "$*" >>"$CALLS"
# The phone's pc-link file: PHONEFLAG holds what "cat" prints; absent, cat fails.
if [[ "$*" == *'shell cat '* ]]; then [[ -f "$PHONEFLAG" ]] && cat "$PHONEFLAG" || exit 1; exit 0; fi
if [[ "$*" == *'reverse --list' ]]; then
	grep -q "reverse tcp:$VIVAC_PAD_PORT tcp:$VIVAC_PAD_PORT" "$CALLS" && printf 'UsbFfs tcp:%s tcp:%s\n' "$VIVAC_PAD_PORT" "$VIVAC_PAD_PORT"
fi
exit 0
FAKE
cat >"$sandbox/bin/wtype" <<'FAKE'
#!/usr/bin/env bash
printf 'wtype %s\n' "$*" >>"$CALLS"
FAKE
cat >"$sandbox/bin/tailscale" <<'FAKE'
#!/usr/bin/env bash
exit 1
FAKE
cat >"$sandbox/bin/vivac-phone-screen" <<'FAKE'
#!/usr/bin/env bash
printf 'phone-screen %s\n' "$*" >>"$CALLS"
FAKE
cat >"$sandbox/bin/stt" <<'FAKE'
#!/usr/bin/env bash
# Last argument is the WAV path: record its size, print a fixed sentence.
wav="${*: -1}"
printf 'stt %s %s lang=%s\n' "$(basename "$wav")" "$(stat -c %s "$wav")" "${1-}" >>"$CALLS"
printf '  hola   desde la voz\n'
FAKE
cat >"$sandbox/bin/aapt2" <<'FAKE'
#!/usr/bin/env bash
[[ -e "$sandbox_flag" ]] && printf "package: name='dev.vivac.launcher' versionCode='77' versionName='1.7'\n"
exit 0
FAKE
chmod +x "$sandbox/bin"/*
mkdir -p "$sandbox/apk"
head -c 300001 /dev/urandom >"$sandbox/apk/app-release.apk"
printf '{"version":3,"elements":[{"type":"SINGLE","versionCode":42,"versionName":"1.4"}]}\n' >"$sandbox/apk/output-metadata.json"
export VIVAC_PAD_APK="$sandbox/apk/app-release.apk" sandbox_flag="$sandbox/aapt-on"

port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export PATH="$sandbox/bin:$PATH" CALLS="$sandbox/calls" ADB="$sandbox/bin/adb" WTYPE="$sandbox/bin/wtype"
export XDG_STATE_HOME="$sandbox/state" VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1
export VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=0.2 PHONEFLAG="$sandbox/phoneflag"
screen_port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
target_port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export VIVAC_SCREEN_PORT="$screen_port" VIVAC_SCREEN_BIND=127.0.0.1 VIVAC_SCREEN_TARGET="127.0.0.1:$target_port"
export VIVAC_PHONE_SCREEN="$sandbox/bin/vivac-phone-screen" VIVAC_PAD_STT="$sandbox/bin/stt --lang es" VIVAC_PAD_LAN=192.168.1.132,192.168.1.103
: >"$CALLS"
: >"$VIVAC_PAD_SINK"

# token: created 0600 in a 0700 directory, stable across runs.
tok="$("$tool" token)"
[[ "$tok" =~ ^[0-9a-f]{64}$ ]] || fail "token is not 64 hex digits: $tok"
tfile="$sandbox/state/vivac/pc-pad/token"
[[ "$(stat -c %a "$tfile")" == 600 ]] || fail "token file is not 0600"
[[ "$(stat -c %a "$(dirname "$tfile")")" == 700 ]] || fail "token dir is not 0700"
[[ "$("$tool" token)" == "$tok" ]] || fail "token changed between runs"

"$tool" serve 2>"$sandbox/serve.log" &
server=$!
for _ in $(seq 50); do
	python3 -c "import socket; socket.create_connection(('127.0.0.1',$port),0.2)" 2>/dev/null && break
	sleep 0.1
done

# client LINES...: connect, authenticate with $TOKEN, send the lines, print
# every reply line, then close (so held buttons are released by the server).
client() {
	python3 - "$port" "${TOKEN-$tok}" "$@" <<'PY'
import socket, sys, time
port, token, lines = int(sys.argv[1]), sys.argv[2], sys.argv[3:]
s = socket.create_connection(("127.0.0.1", port), 3)
f = s.makefile("rwb", buffering=0)
f.write(("VIVAC-PAD 1 %s\n" % token).encode())
first = f.readline().decode().rstrip("\n")
print(first)
if first.startswith("OK"):
    for l in lines:
        f.write((l + "\n").encode())
        if l == "p":
            print(f.readline().decode().rstrip("\n"))
    time.sleep(0.3)
s.close()
PY
}
sink_has() { grep -qxF -- "$1" "$VIVAC_PAD_SINK" || fail "sink lacks: $1 (has: $(tr '\n' '|' <"$VIVAC_PAD_SINK"))"; }

[[ "$(TOKEN=wrong client)" == NO ]] || fail "wrong token was not refused"
out="$(client p)"
[[ "$(head -n1 <<<"$out")" == "OK $(uname -n)" ]] || fail "right token: $out"
[[ "$(tail -n1 <<<"$out")" == pong ]] || fail "p did not answer pong"

: >"$VIVAC_PAD_SINK"
client 'm 5 -3' >/dev/null
sink_has 'EV_REL REL_X 5'
sink_has 'EV_REL REL_Y -3'
sink_has 'EV_SYN SYN_REPORT 0'

client 'm 99999 -99999' >/dev/null
sink_has 'EV_REL REL_X 2000'
sink_has 'EV_REL REL_Y -2000'

: >"$VIVAC_PAD_SINK"
client 'c left' >/dev/null
[[ "$(rg -v SYN "$VIVAC_PAD_SINK" | tr '\n' '|')" == 'EV_KEY BTN_LEFT 1|EV_KEY BTN_LEFT 0|' ]] || fail "c left: $(tr '\n' '|' <"$VIVAC_PAD_SINK")"

: >"$VIVAC_PAD_SINK"
client 'b right 1' >/dev/null
sink_has 'EV_KEY BTN_RIGHT 1'
sink_has 'EV_KEY BTN_RIGHT 0'

: >"$VIVAC_PAD_SINK"
client 'w 0 240' >/dev/null
sink_has 'EV_REL REL_WHEEL_HI_RES 240'
sink_has 'EV_REL REL_WHEEL 2'

: >"$VIVAC_PAD_SINK"
client 'w 0 60' 'w 0 60' >/dev/null
[[ "$(rg -c 'REL_WHEEL 1$' "$VIVAC_PAD_SINK")" == 1 ]] || fail "wheel remainder not accumulated"

: >"$VIVAC_PAD_SINK"
client 'k alt+tab' >/dev/null
[[ "$(rg -v SYN "$VIVAC_PAD_SINK" | tr '\n' '|')" == 'EV_KEY KEY_LEFTALT 1|EV_KEY KEY_TAB 1|EV_KEY KEY_TAB 0|EV_KEY KEY_LEFTALT 0|' ]] || fail "alt+tab: $(tr '\n' '|' <"$VIVAC_PAD_SINK")"

: >"$VIVAC_PAD_SINK"
client 'k SUPER' >/dev/null
[[ "$(rg -v SYN "$VIVAC_PAD_SINK" | tr '\n' '|')" == 'EV_KEY KEY_LEFTMETA 1|EV_KEY KEY_LEFTMETA 0|' ]] || fail "super tap"

: >"$VIVAC_PAD_SINK"
client 'k nonsense' 'k ctrl+nonsense' 'zzz' 'm x y' >/dev/null
[[ ! -s "$VIVAC_PAD_SINK" ]] || fail "unknown lines emitted events: $(tr '\n' '|' <"$VIVAC_PAD_SINK")"

client 't hola ñ' >/dev/null
grep -qxF -- 'wtype -- hola ñ' "$CALLS" || fail "wtype call: $(tr '\n' '|' <"$CALLS")"

# s on / s off run the phone-screen tool in the background.
client 's on' 's off' >/dev/null
sleep 0.3
grep -qxF 'phone-screen on' "$CALLS" || fail "s on: $(tr '\n' '|' <"$CALLS")"
grep -qxF 'phone-screen off' "$CALLS" || fail "s off: $(tr '\n' '|' <"$CALLS")"

# v N + WAV: transcribed by the STT command, typed like t, temp file removed.
python3 - "$port" "$tok" <<'PY'
import socket, sys, time
port, token = int(sys.argv[1]), sys.argv[2]
wav = b"RIFF" + (36).to_bytes(4, "little") + b"WAVEfmt " + b"\0" * 28
s = socket.create_connection(("127.0.0.1", port), 3)
f = s.makefile("rwb", buffering=0)
f.write(("VIVAC-PAD 1 %s\n" % token).encode())
assert f.readline().startswith(b"OK")
f.write(b"v %d\n" % len(wav) + wav)
f.write(b"p\n")
assert f.readline() == b"pong\n"  # the line after the audio still parses
time.sleep(0.5)
PY
sleep 0.3
grep -qE '^stt pad-.*\.wav 44 lang=--lang$' "$CALLS" || fail "stt call: $(tr '\n' '|' <"$CALLS")"
grep -qxF 'wtype -- hola desde la voz' "$CALLS" || fail "voice not typed: $(tr '\n' '|' <"$CALLS")"
! compgen -G "${TMPDIR:-/tmp}/pad-*.wav" >/dev/null || fail "temp WAV left behind"

# Screen relay: NO on a bad token, NOSCREEN without a target, OK and bytes with one.
relay() { # relay TOKEN [PAYLOAD]: print the first reply line, then the echo of PAYLOAD
	python3 - "$screen_port" "$1" "${2-}" <<'PY'
import socket, sys
port, token, payload = int(sys.argv[1]), sys.argv[2], sys.argv[3]
s = socket.create_connection(("127.0.0.1", port), 3)
f = s.makefile("rwb", buffering=0)
f.write(("VIVAC-SCREEN 1 %s\n" % token).encode())
print(f.readline().decode().rstrip("\n"))
if payload:
    s.sendall(payload.encode())
    s.settimeout(3)
    got = b""
    while payload.encode() not in got:
        d = s.recv(100)
        if not d:
            break
        got += d
    print(got.decode())
PY
}
[[ "$(relay wrong)" == NO ]] || fail "relay accepted a bad token"
[[ "$(relay "$tok")" == NOSCREEN ]] || fail "relay without target: $(relay "$tok")"
python3 - "$target_port" <<'PY' &
import socket, sys
srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
srv.bind(("127.0.0.1", int(sys.argv[1]))); srv.listen(1)
srv.settimeout(10)
c, _ = srv.accept(); c.sendall(b"RFB 003.008\n")
while True:
    d = c.recv(100)
    if not d: break
    c.sendall(d)
PY
target=$!
sleep 0.4
out="$(relay "$tok" ping)"
kill "$target" 2>/dev/null || true
[[ "$(head -n1 <<<"$out")" == OK ]] || fail "relay with target: $out"
[[ "$out" == *'RFB 003.008'* && "$out" == *ping* ]] || fail "relay did not carry bytes both ways: $out"

# u?: the newest launcher APK. "u <versionCode> <nbytes>\n" + the bytes, or "u none\n".
upd() {
	python3 - "$port" "${TOKEN-$tok}" "$1" <<'PY'
import hashlib, socket, sys
port, token, cmd =int(sys.argv[1]), sys.argv[2], sys.argv[3]
s = socket.create_connection(("127.0.0.1", port), 5)
f = s.makefile("rwb", buffering=0)
f.write(("VIVAC-PAD 1 %s\n" % token).encode())
ok = f.readline()
if not ok.startswith(b"OK"):
    print(ok.decode().strip()); sys.exit(0)
f.write((cmd + "\n").encode())
head = f.readline().decode().rstrip("\n")
parts = head.split(" ")
if len(parts) == 3:
    want = int(parts[2]); data = b""
    while len(data) < want:
        d = f.read(want - len(data))
        if not d: break
        data += d
    f.write(b"p\n")
    after = f.readline()
    open(sys.argv[3] + ".out" if False else "/dev/null", "wb")
    sys.stdout.write("%s|%s|%s\n" % (head, hashlib.sha256(data).hexdigest(), after.decode().strip()))
else:
    print(head)
PY
}
want_sha="$(sha256sum "$sandbox/apk/app-release.apk" | cut -d' ' -f1)"
[[ "$(upd 'u?')" == "u 42 300001|$want_sha|pong" ]] || fail "u? with metadata: $(upd 'u?')"
# uv?: only the versionCode, one line and no file, so the phone can ask every minute.
[[ "$(upd 'uv?')" == "uv 42" ]] || fail "uv? with metadata: $(upd 'uv?')"
[[ "$(TOKEN=wrong upd 'u?')" == NO ]] || fail "u? answered with a bad token"
mv "$sandbox/apk/output-metadata.json" "$sandbox/apk/meta.off"
[[ "$(upd 'u?')" == "u none" ]] || fail "u? without versionCode source: $(upd 'u?')"
[[ "$(upd 'uv?')" == "uv none" ]] || fail "uv? without versionCode source: $(upd 'uv?')"
: >"$sandbox_flag"
[[ "$(upd 'u?')" == "u 77 300001|$want_sha|pong" ]] || fail "u? aapt2 fallback: $(upd 'u?')"
[[ "$(upd 'uv?')" == "uv 77" ]] || fail "uv? aapt2 fallback: $(upd 'uv?')"
rm -f "$sandbox_flag" "$sandbox/apk/app-release.apk"
[[ "$(upd 'u?')" == "u none" ]] || fail "u? without apk: $(upd 'u?')"
[[ "$(upd 'uv?')" == "uv none" ]] || fail "uv? without apk: $(upd 'uv?')"

# Pairing and reverse for the phone that is "device", once; never for the offline one.
sleep 0.6
grep -qxF "adb -s PHONE1 reverse tcp:$port tcp:$port" "$CALLS" || fail "no reverse"
[[ "$(rg -c "^adb -s PHONE1 reverse tcp:$port tcp:$port$" "$CALLS")" == 1 ]] || fail "reverse repeated"
[[ "$(rg -c 'PC_PAIR' "$CALLS")" == 1 ]] || fail "pairing not sent exactly once"
rg -qF -- "-a dev.vivac.launcher.PC_PAIR -n dev.vivac.launcher/.pc.PairReceiver --es token $tok --es host $(uname -n) --es lan 192.168.1.132 --ei port $port" "$CALLS" || fail "pairing broadcast: $(rg PC_PAIR "$CALLS")"
if rg -q 'wifi' "$CALLS"; then fail "wifi sent without Tailscale"; fi
if rg -q 'GHOST2|tcpip' "$CALLS"; then fail "touched an offline phone or ran adb tcpip"; fi

# pair: sends it again, on demand.
"$tool" pair >/dev/null
[[ "$(rg -c 'PC_PAIR' "$CALLS")" == 2 ]] || fail "pair did not send"

# Link off (S1): "L off" writes the flag; every pusher stands down (no reverse,
# no pairing broadcast, the relay answers NO) and the phone screen goes off once.
flag="$sandbox/state/vivac/pc-pad/link-off"
[[ ! -e "$flag" ]] || fail "the link starts off"
[[ "$("$tool" link status)" == on ]] || fail "link status with no flag"
: >"$CALLS"
client 'L off' >/dev/null
sleep 0.8
[[ -e "$flag" ]] || fail "L off wrote no flag"
[[ "$("$tool" link status)" == off ]] || fail "link status with the flag"
rg -qF -- "adb -s PHONE1 reverse --remove tcp:$port" "$CALLS" || fail "L off left the USB reverse: $(tr '\n' '|' <"$CALLS")"
[[ "$(rg -c '^phone-screen off$' "$CALLS")" == 1 ]] || fail "L off did not turn the phone screen off once: $(tr '\n' '|' <"$CALLS")"
# From here on (the fake lists no reverse after the log was cleared, so a tick
# in flight before the flag may still have pushed above): nothing pushes, and a
# second L off does not stand the screen down again.
: >"$CALLS"
client 'L off' >/dev/null
sleep 0.6
if rg -q '^phone-screen off$' "$CALLS"; then fail "a second L off ran phone-screen off again"; fi
if rg -q "reverse tcp:|PC_PAIR|am broadcast" "$CALLS"; then fail "a pusher ran with the link off: $(tr '\n' '|' <"$CALLS")"; fi
[[ "$(relay "$tok")" == NO ]] || fail "the relay served a screen with the link off"
"$tool" pair >/dev/null 2>&1 || true
if rg -q "PC_PAIR" "$CALLS"; then fail "pair broadcast with the link off"; fi
# A phone with no pc-link file (an older launcher) leaves the flag alone (S7).
sleep 0.6
[[ -e "$flag" ]] || fail "a missing phone file cleared the flag"
# The phone's own file wins: cat on clears the flag and the reverse comes back.
printf 'on\n' >"$PHONEFLAG"
sleep 0.8
[[ ! -e "$flag" ]] || fail "the phone's file saying on did not clear the flag"
rg -qF -- "adb -s PHONE1 reverse tcp:$port tcp:$port" "$CALLS" || fail "the reverse did not come back with the link on: $(tr '\n' '|' <"$CALLS")"
[[ "$(relay "$tok")" == NOSCREEN ]] || fail "the relay stayed shut with the link on"
# ... and the file saying off sets it, with a garbage value changing nothing.
printf 'off\n' >"$PHONEFLAG"
sleep 0.8
[[ -e "$flag" ]] || fail "the phone's file saying off did not set the flag"
printf 'maybe\n' >"$PHONEFLAG"
sleep 0.6
[[ -e "$flag" ]] || fail "a garbage phone file cleared the flag"
rm -f "$PHONEFLAG"
client 'L on' >/dev/null
sleep 0.5
[[ ! -e "$flag" ]] || fail "L on left the flag"
"$tool" link off >/dev/null
[[ -e "$flag" ]] || fail "link off wrote no flag"
"$tool" link on >/dev/null
[[ ! -e "$flag" ]] || fail "link on left the flag"
sleep 0.6

# publish: the APK the phone is offered is a stable copy, not the live Gradle
# output (every rebuild would otherwise look like a newer version).
pubsrc="$sandbox/gradle/release"
mkdir -p "$pubsrc"
head -c 1234 /dev/urandom >"$pubsrc/app-release.apk"
printf '{"version":3,"elements":[{"type":"SINGLE","versionCode":99}]}\n' >"$pubsrc/output-metadata.json"
pubdata="$sandbox/data"
[[ "$(env -u VIVAC_PAD_APK XDG_DATA_HOME="$pubdata" "$tool" apk)" == "$pubdata/vivac/launcher/app-release.apk" ]] || fail "default APK path is not under XDG_DATA_HOME"
case "$(env -u VIVAC_PAD_APK -u XDG_DATA_HOME HOME="$sandbox/home" "$tool" apk)" in
"$sandbox/home/.local/share/vivac/launcher/app-release.apk") ;;
*) fail "default APK path has no ~/.local/share fallback" ;;
esac
env -u VIVAC_PAD_APK XDG_DATA_HOME="$pubdata" "$tool" publish "$pubsrc/app-release.apk" >/dev/null || fail "publish failed"
cmp -s "$pubsrc/app-release.apk" "$pubdata/vivac/launcher/app-release.apk" || fail "publish did not copy the APK"
cmp -s "$pubsrc/output-metadata.json" "$pubdata/vivac/launcher/output-metadata.json" || fail "publish did not copy the metadata"
[[ -z "$(fd -t f 'tmp|\.part' "$pubdata" 2>/dev/null)" ]] || fail "publish left a temp file"
env -u VIVAC_PAD_APK XDG_DATA_HOME="$pubdata" "$tool" publish "$sandbox/nope.apk" >/dev/null 2>&1 && fail "publish accepted a missing APK"

kill -0 "$server" 2>/dev/null || fail "server died"
echo "ok: vivac-pc-pad"
