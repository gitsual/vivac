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
# CATSLEEP present: the value is read at once but only printed a second later (a stale read).
if [[ "$*" == *'shell cat '* ]]; then
	[[ -f "$PHONEFLAG" ]] || exit 1
	val="$(cat "$PHONEFLAG")"
	[[ -e "$CATSLEEP" ]] && sleep 1
	printf '%s\n' "$val"
	exit 0
fi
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
cat >"$sandbox/bin/kitty-fake" <<'FAKE'
#!/usr/bin/env bash
# kitty @ --to unix:PATH get-text --extent screen: logs the call, prints the window's text
# from $sandbox/kitty-text/<socket name> (absent: the window does not answer).
# `@ ls` comes from the session scan (see test_pc_sessions.sh): logged apart, it serves nothing here.
[[ "$4" == ls ]] && { printf 'kitty-ls %s\n' "$*" >>"$CALLS"; exit 1; }
printf 'kitty %s\n' "$*" >>"$CALLS"
sock="${3#unix:}"
src="$KITTY_TEXT/$(basename "$sock")"
[[ -f "$src" ]] || exit 1
cat "$src"
FAKE
chmod +x "$sandbox/bin"/*
mkdir -p "$sandbox/apk" "$sandbox/kitty-text"
export VIVAC_KITTY="$sandbox/bin/kitty-fake" KITTY_TEXT="$sandbox/kitty-text" VIVAC_PAD_TEXT_EVERY=0.3
head -c 300001 /dev/urandom >"$sandbox/apk/app-release.apk"
printf '{"version":3,"elements":[{"type":"SINGLE","versionCode":42,"versionName":"1.4"}]}\n' >"$sandbox/apk/output-metadata.json"
export VIVAC_PAD_APK="$sandbox/apk/app-release.apk" sandbox_flag="$sandbox/aapt-on"

# Native workspaces feed: a fake hyprctl (state in files), a fake socket2 (a UNIX
# socket that forwards whatever is appended to events.in and counts its
# clients), and a fake vivac-pc-windows that logs the actions it is given.
mkdir -p "$sandbox/hypr" "$sandbox/run/hypr/fakesig"
cat >"$sandbox/bin/hyprctl-fake" <<'FAKE'
#!/usr/bin/env bash
case "$*" in
'-j clients') cat "$HYPR_STATE/clients.json" ;;
'-j monitors') cat "$HYPR_STATE/monitors.json" ;;
'-j activewindow') cat "$HYPR_STATE/active.json" ;;
*) exit 2 ;;
esac
FAKE
cat >"$sandbox/bin/pc-windows-fake" <<'FAKE'
#!/usr/bin/env bash
printf 'win %s\n' "$*" >>"$CALLS"
[[ -e "$SLOWWIN" ]] && sleep 3
if [[ "$1" == capture ]]; then
	[[ "$2" == 0xdead ]] && exit 1
	head -c 30000 /dev/zero | tr '\0' 'J'
fi
FAKE
cat >"$sandbox/s2.py" <<'FAKE'
import os, select, socket, sys, time
path, events, count = sys.argv[1:4]
srv = socket.socket(socket.AF_UNIX); srv.bind(path); srv.listen(8); srv.setblocking(False)
conns, pos = [], 0
def report():
    open(count, "w").write(str(len(conns)))
report()
while True:
    r, _, _ = select.select([srv] + conns, [], [], 0.05)
    for s in r:
        if s is srv:
            c, _ = srv.accept(); conns.append(c); report()
        else:
            try:
                d = s.recv(4096)
            except OSError:
                d = b""
            if not d:
                conns.remove(s); s.close(); report()
    try:
        data = open(events, "rb").read()
    except OSError:
        data = b""
    if len(data) > pos:
        chunk, pos = data[pos:], len(data)
        for c in list(conns):
            try:
                c.sendall(chunk)
            except OSError:
                conns.remove(c); report()
FAKE
chmod +x "$sandbox/bin"/*
export HYPR_STATE="$sandbox/hypr" HYPRCTL="$sandbox/bin/hyprctl-fake" VIVAC_PC_WINDOWS="$sandbox/bin/pc-windows-fake"
export XDG_RUNTIME_DIR="$sandbox/run" HYPRLAND_INSTANCE_SIGNATURE=fakesig
: >"$sandbox/events.in"

port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export PATH="$sandbox/bin:$PATH" CALLS="$sandbox/calls" ADB="$sandbox/bin/adb" WTYPE="$sandbox/bin/wtype"
export XDG_STATE_HOME="$sandbox/state" VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1
export VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=0.2 PHONEFLAG="$sandbox/phoneflag"
export CATSLEEP="$sandbox/catsleep" SLOWWIN="$sandbox/slowwin" VIVAC_PAD_SEND_TIMEOUT=1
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

# n swap: the phone asks for the two sets to trade places (phone-screen swap, in the background).
client 'n swap' >/dev/null
sleep 0.3
grep -qxF 'phone-screen swap' "$CALLS" || fail "n swap: $(tr '\n' '|' <"$CALLS")"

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
client 'n swap' >/dev/null
sleep 0.3
if rg -q '^phone-screen swap$' "$CALLS"; then fail "n swap ran with the link off"; fi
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

# W1: a phone-file read that began before an "L off" must not undo it, even when it
# comes back (stale) saying on after the flag was set: no reverse, no pairing.
printf 'on\n' >"$PHONEFLAG"
sleep 0.5
: >"$CATSLEEP"
: >"$CALLS"
for _ in $(seq 60); do rg -q 'shell cat' "$CALLS" && break; sleep 0.05; done
sleep 0.15
printf 'off\n' >"$PHONEFLAG"
client 'L off' >/dev/null
: >"$CALLS"
sleep 2.5
rm -f "$CATSLEEP"
[[ -e "$flag" ]] || fail "a stale phone read cleared the flag set by L off"
if rg -q "reverse tcp:|PC_PAIR" "$CALLS"; then fail "a stale phone read re-pushed after L off: $(tr '\n' '|' <"$CALLS")"; fi
rm -f "$PHONEFLAG"
client 'L on' >/dev/null
sleep 0.5
[[ ! -e "$flag" ]] || fail "L on left the flag"

# W2: link off by hand is sticky: neither the phone's file saying on nor L on clears
# it; only link on by hand does.
"$tool" link off >/dev/null
printf 'on\n' >"$PHONEFLAG"
sleep 1.2
[[ -e "$flag" ]] || fail "the phone's file overrode link off by hand"
client 'L on' >/dev/null
sleep 0.5
[[ -e "$flag" ]] || fail "L on overrode link off by hand"
"$tool" link on >/dev/null
[[ ! -e "$flag" ]] || fail "link on by hand left the flag"
sleep 0.6
rm -f "$PHONEFLAG"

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

# publish with no metadata beside the source drops the stale one, and stages in a
# temp dir that is gone afterwards.
rm -f "$pubsrc/output-metadata.json"
env -u VIVAC_PAD_APK XDG_DATA_HOME="$pubdata" "$tool" publish "$pubsrc/app-release.apk" >/dev/null || fail "second publish failed"
[[ ! -e "$pubdata/vivac/launcher/output-metadata.json" ]] || fail "publish left a stale output-metadata.json"
[[ -z "$(fd -H -t d . "$pubdata/vivac/launcher" 2>/dev/null)" ]] || fail "publish left a temp dir"

# --- Native workspaces feed (S3b) -------------------------------------------------------------------
# n on: a snapshot, then deltas read from socket2; n off closes socket2; two
# clients share one socket2 reader; the phone's set follows the swap; at most
# four n lines a second; a, i? and the n lines never interleave on the wire.
cat >"$HYPR_STATE/clients.json" <<'JSON'
[{"address":"0xa1","mapped":true,"workspace":{"id":11,"name":"11"},"class":"kitty","title":"one"},
 {"address":"0xa2","mapped":true,"workspace":{"id":13,"name":"13"},"class":"firefox","title":"two"},
 {"address":"0xb1","mapped":true,"workspace":{"id":3,"name":"3"},"class":"kitty","title":"mine"}]
JSON
cat >"$HYPR_STATE/monitors.json" <<'JSON'
[{"name":"HDMI-A-1","activeWorkspace":{"id":3}},{"name":"VIVAC-PHONE","activeWorkspace":{"id":13}}]
JSON
printf '{"address":"0xa1"}\n' >"$HYPR_STATE/active.json"
python3 "$sandbox/s2.py" "$sandbox/run/hypr/fakesig/.socket2.sock" "$sandbox/events.in" "$sandbox/s2.count" &
s2=$!
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null || true; kill "$s2" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
for _ in $(seq 50); do [[ -S "$sandbox/run/hypr/fakesig/.socket2.sock" ]] && break; sleep 0.1; done
: >"$CALLS"
python3 - "$port" "$tok" "$sandbox" <<'PY' || fail "native feed scenario failed (see above)"
import hashlib, json, os, socket, subprocess, sys, time
port, token, sb = int(sys.argv[1]), sys.argv[2], sys.argv[3]
state = sb + "/hypr"
def put(name, obj):
    tmp = "%s/%s.tmp" % (state, name)
    open(tmp, "w").write(json.dumps(obj)); os.replace(tmp, "%s/%s" % (state, name))
def event(line):
    open(sb + "/events.in", "a").write(line + "\n")
def clients(*rows):
    put("clients.json", [{"address": a, "mapped": True, "workspace": {"id": w, "name": str(w)}, "class": c, "title": t} for a, w, c, t in rows])
def fail(msg):
    print("FAIL: " + msg); sys.exit(1)

class Pad:
    def __init__(self):
        self.s = socket.create_connection(("127.0.0.1", port), 3)
        self.f = self.s.makefile("rwb", buffering=0)
        self.f.write(("VIVAC-PAD 1 %s\n" % token).encode())
        if not self.f.readline().startswith(b"OK"):
            fail("no OK")
        self.s.settimeout(0.05)
        self.buf = b""
        self.lines = []      # (time, text)
        self.images = {}
    def send(self, line):
        self.f.write((line + "\n").encode())
    def pump(self, secs):
        end = time.time() + secs
        while time.time() < end:
            try:
                d = self.s.recv(65536)
            except socket.timeout:
                continue
            if not d:
                return
            self.buf += d
            while b"\n" in self.buf:
                head, _, rest = self.buf.partition(b"\n")
                text = head.decode()
                if text.startswith("i ") and not text.endswith(" none"):
                    n = int(text.split(" ")[2])
                    if len(rest) < n:
                        break
                    self.images[text.split(" ")[1]] = rest[:n]
                    rest = rest[n:]
                self.buf = rest
                self.lines.append((time.time(), text))
    def wait(self, pred, secs=3):
        end = time.time() + secs
        while time.time() < end:
            for t, l in self.lines:
                if pred(l):
                    return l
            self.pump(0.1)
        fail("timed out; got %r" % [l[:80] for _, l in self.lines])
    def n(self, kind):
        return [l for _, l in self.lines if l.startswith("n " + kind + " ")]
    def close(self):
        self.f.close()
        self.s.close()

def jn(line):
    return json.loads(line.split(" ", 2)[2])
def s2count():
    try: return int(open(sb + "/s2.count").read() or 0)
    except OSError: return 0

# 1. n on: a full snapshot, only the phone's set, ten slots.
a = Pad()
a.pump(0.5)
if a.lines: fail("an unsolicited line before n on: %r" % a.lines)
a.send("n on")
snap = jn(a.wait(lambda l: l.startswith("n snap ")))
if snap["set"] != 11 or snap["shown"] != 13 or snap["focus"] != "0xa1": fail("snapshot meta: %r" % snap)
if [w["id"] for w in snap["ws"]] != list(range(11, 21)): fail("not ten slots 11-20: %r" % [w["id"] for w in snap["ws"]])
ws = {w["id"]: w["windows"] for w in snap["ws"]}
if ws[11] != [{"a": "0xa1", "c": "kitty", "t": "one"}] or ws[13] != [{"a": "0xa2", "c": "firefox", "t": "two"}]: fail("windows: %r" % ws)
if any(x["a"] == "0xb1" for w in snap["ws"] for x in w["windows"]): fail("a window of the computer leaked into the snapshot")
if s2count() != 1: fail("socket2 clients: %d" % s2count())

# 2. A new window: one ws delta for that workspace.
clients(("0xa1", 11, "kitty", "one"), ("0xa2", 13, "firefox", "two"), ("0xb1", 3, "kitty", "mine"), ("0xa3", 12, "kitty", "three"))
event("openwindow>>a3,12,kitty,three")
d = jn(a.wait(lambda l: l.startswith("n ws ")))
if d["id"] != 12 or d["windows"] != [{"a": "0xa3", "c": "kitty", "t": "three"}]: fail("ws delta: %r" % d)
if len(a.n("snap")) != 1: fail("a delta was sent as a snapshot")

# 3. Focus: a meta line.
put("active.json", {"address": "0xa3"})
event("activewindowv2>>a3")
m = jn(a.wait(lambda l: l.startswith("n meta ")))
if m != {"shown": 13, "focus": "0xa3"}: fail("meta: %r" % m)

# 4. A title change waits for its 500 ms debounce.
clients(("0xa1", 11, "kitty", "one"), ("0xa2", 13, "firefox", "two"), ("0xb1", 3, "kitty", "mine"), ("0xa3", 12, "kitty", "three!"))
before = len(a.n("ws")); t0 = time.time()
event("windowtitlev2>>a3,three!")
a.wait(lambda l: l.startswith("n ws ") and "three!" in l)
if time.time() - t0 < 0.4: fail("title change not debounced (%.2fs)" % (time.time() - t0))

# 5. Two clients share one socket2 reader; the second gets its own snapshot.
b = Pad()
b.send("n on")
snap_b = jn(b.wait(lambda l: l.startswith("n snap ")))
if {x["a"] for w in snap_b["ws"] for x in w["windows"]} != {"0xa1", "0xa2", "0xa3"}: fail("second snapshot: %r" % snap_b)
a.pump(0.6)
if len(a.n("snap")) != 1: fail("the first client got the second one's snapshot")
if s2count() != 1: fail("two clients opened %d socket2 readers" % s2count())

# 6. The swap changes the set: a new snapshot with set 1.
open(sb + "/run/vivac-phone-screen.swapped", "w").close()
put("monitors.json", [{"name": "HDMI-A-1", "activeWorkspace": {"id": 13}}, {"name": "VIVAC-PHONE", "activeWorkspace": {"id": 3}}])
event("moveworkspacev2>>3,3,VIVAC-PHONE")
sw = jn(a.wait(lambda l: l.startswith("n snap ") and '"set":1,' in l.replace(" ", "")))
if sw["set"] != 1 or [w["id"] for w in sw["ws"]] != list(range(1, 11)) or sw["shown"] != 3: fail("swapped snapshot: %r" % sw)
if not any(x["a"] == "0xb1" for w in sw["ws"] for x in w["windows"]): fail("swapped set lacks the computer's old window")
os.unlink(sb + "/run/vivac-phone-screen.swapped")
put("monitors.json", [{"name": "HDMI-A-1", "activeWorkspace": {"id": 3}}, {"name": "VIVAC-PHONE", "activeWorkspace": {"id": 13}}])
event("moveworkspacev2>>3,3,HDMI-A-1")
a.wait(lambda l: l.startswith("n snap ") and '"set":11,' in l.replace(" ", ""))

# 7. Rate: a burst of changes is merged, never more than four lines in a second.
mark = len(a.lines)
for i in range(12):
    clients(("0xa1", 11, "kitty", "one"), ("0xa2", 13 if i % 2 else 14, "firefox", "two"), ("0xa3", 12, "kitty", "three!"), ("0xc%d" % i, 15 + i % 5, "k", "x%d" % i))
    event("openwindow>>c%d,%d,k,x" % (i, 15 + i % 5))
    time.sleep(0.08)
a.pump(2.5)
times = [t for t, l in a.lines[mark:] if l.startswith(("n snap ", "n ws ", "n meta "))]
if not times: fail("a burst produced nothing")
for t in times:
    if sum(1 for u in times if t <= u < t + 1.0) > 4: fail("more than 4 n lines in a second: %r" % [round(u - times[0], 2) for u in times])
# ... and the other ten desktops (n rest) come at most once a second on top of those, however many events there are
rests = [t for t, l in a.lines if l.startswith("n rest ")]
for t in rests:
    if sum(1 for u in rests if t <= u < t + 0.9) > 1: fail("more than one n rest in a second: %r" % [round(u - rests[0], 2) for u in rests])
# ... and the merged result equals a fresh snapshot.
fresh = Pad(); fresh.send("n on")
fs = jn(fresh.wait(lambda l: l.startswith("n snap ")))
def apply(model, lines):
    cur = json.loads(json.dumps(model))
    for l in lines:
        k = l.split(" ", 2)[1]
        if k == "snap": cur = jn(l)
        elif k == "ws":
            d = jn(l)
            for i, w in enumerate(cur["ws"]):
                if w["id"] == d["id"]: cur["ws"][i] = d
        elif k == "meta": cur.update(jn(l))
    return cur
if apply({}, [l for _, l in a.lines if l.startswith("n ")]) != fs: fail("deltas do not add up to a fresh snapshot")
fresh.close()

# 8. a f|x|m: validated, no reply; a bad or foreign address never reaches the helper.
open(sb + "/calls", "w").close()
for l in ["a f 0xa1", "a x 0xa2", "a m 0xa2 14", "a x nope", "a x 0xA2", "a m 0xa2 123", "a m 0xa2", "a q 0xa1", "a x 0xa2; touch /tmp/x", "a f 0x" + "1" * 17]:
    a.send(l)
time.sleep(0.8)
calls = [c for c in open(sb + "/calls").read().splitlines() if c.startswith("win ")]
want = ["win focus 0xa1", "win close 0xa2", "win move 0xa2 14"]
if sorted(calls) != sorted(want): fail("helper calls: %r" % calls)

# 9. i?: the JPEG framed, under the write lock while deltas flow; i ADDR none on failure.
digest = hashlib.sha256(b"J" * 30000).hexdigest()
for i in range(6):
    clients(("0xa1", 11, "kitty", "one"), ("0xa2", 13, "firefox", "two"), ("0xa3", 12, "kitty", "three!"), ("0xd%d" % i, 16, "k", "y"))
    event("openwindow>>d%d,16,k,y" % i)
    a.send("i? 0xa2")
    time.sleep(0.3)
a.send("i? 0xdead")
a.send("i? nope")
a.pump(1.5)
if "0xa2" not in a.images or hashlib.sha256(a.images["0xa2"]).hexdigest() != digest: fail("image bytes damaged or missing: %r" % list(a.images))
if not any(l == "i 0xdead none" for _, l in a.lines): fail("no 'i 0xdead none' for a failed capture")
if any("nope" in l for _, l in a.lines): fail("answered a malformed address")
bad = [l for _, l in a.lines if not (l.startswith(("n ", "i ", "pong")) )]
if bad: fail("stray lines on the wire: %r" % bad[:3])

# 10. n off: this client hears nothing more; the last one closes socket2.
a.send("n off"); time.sleep(0.4)
mark = len(a.lines)
clients(("0xa1", 11, "kitty", "one"), ("0xa9", 19, "kitty", "late"))
event("openwindow>>a9,19,kitty,late")
b.wait(lambda l: "0xa9" in l)
a.pump(0.6)
if any(l.startswith("n ") for _, l in a.lines[mark:]): fail("n lines after n off")
if s2count() != 1: fail("socket2 closed with a subscriber left (%d)" % s2count())
b.send("n off"); time.sleep(0.6)
if s2count() != 0: fail("socket2 still open with no subscriber (%d)" % s2count())
# a client that goes away without n off frees socket2 too
c = Pad(); c.send("n on"); c.wait(lambda l: l.startswith("n snap ")); c.close(); time.sleep(0.8)
if s2count() != 0: fail("a dropped client left socket2 open (%d)" % s2count())
a.close(); b.close()

# 11. Terminal text: while subscribed, the visible text of the kitty windows (those with a kitty
# socket in XDG_RUNTIME_DIR) of the workspace the phone says it shows, as one "n text" line with the
# changed windows only; nothing for windows without a socket, nothing resent unchanged, never through a shell.
def rows(*r):
    put("clients.json", [{"address": a, "mapped": True, "workspace": {"id": w, "name": str(w)}, "class": c, "title": t, "pid": p} for a, w, c, t, p in r])
def sock(name):
    path = sb + "/run/" + name
    s = socket.socket(socket.AF_UNIX); s.bind(path); return s
def text(pid, body):
    open(sb + "/kitty-text/kitty-%s" % pid, "w").write(body)
def kcalls():
    return [c for c in open(sb + "/calls").read().splitlines() if c.startswith("kitty ")]
def texts(pad):
    return [jn(l) for _, l in pad.lines if l.startswith("n text ")]
rows(("0xa1", 11, "kitty", "one", 4242), ("0xa2", 13, "firefox", "two", 4243), ("0xa3", 12, "kitty", "three", 4244),
     ("0xa4", 12, "kitty", "evil", 4245), ("0xa5", 12, "kitty", "dead", 4246), ("0xb1", 3, "kitty", "mine", 4247), ("0xa6", 14, "kitty", "link", 4248))
put("monitors.json", [{"name": "HDMI-A-1", "activeWorkspace": {"id": 3}}, {"name": "VIVAC-PHONE", "activeWorkspace": {"id": 13}}])
socks = [sock("kitty-4242"), sock("kitty-4244"), sock("kitty-4246"), sock("kitty-4247")]
os.makedirs(sb + "/outside", exist_ok=True)
socks.append(socket.socket(socket.AF_UNIX)); socks[-1].bind(sb + "/outside/evil.sock")
os.symlink(sb + "/outside/evil.sock", sb + "/run/kitty-4245")
socks.append(sock("real.sock"))
os.symlink(sb + "/run/real.sock", sb + "/run/kitty-4248")  # a symlink that stays inside the run dir
body = "".join("\x1b[31mline %02d\x1b[0m %s\n\n" % (i, "x" * 90 if i == 20 else "") for i in range(30))
text(4242, body)
text(4244, "$ make\nbuilt ok\n")
text(4247, "mine\n")
open(sb + "/calls", "w").close()
t = Pad(); t.send("n on")
t.wait(lambda l: l.startswith("n snap "))
t.pump(1.0)
if t.n("text") or kcalls(): fail("text for a workspace without a kitty socket: %r %r" % (t.n("text"), kcalls()))
t.send("n ws 11")
tx = texts(t) or [jn(t.wait(lambda l: l.startswith("n text ")))]
w = {x["a"]: x["l"] for x in tx[0]["t"]}
if set(w) != {"0xa1"}: fail("text windows: %r" % list(w))
if len(w["0xa1"]) != 14 or w["0xa1"][-1] != "line 29" or w["0xa1"][0] != "line 16": fail("last 14 non-empty lines: %r" % w["0xa1"])
if any(len(x) > 120 or "\x1b" in x or x != x.rstrip() for x in w["0xa1"]): fail("a line too long, with ANSI or trailing spaces: %r" % w["0xa1"])
if [len(x) for x in w["0xa1"]].count(98) != 1: fail("a 98-column line must reach the phone whole (it wraps there): %r" % [len(x) for x in w["0xa1"]])
if len([l for _, l in t.lines if l.startswith("n text ")][0]) > 2600: fail("text line over the cap")
if kcalls()[0] != "kitty @ --to unix:%s/run/kitty-4242 get-text --extent screen" % sb: fail("kitty call: %r" % kcalls()[0])
# Unchanged: not sent again, though it is read again.
t.pump(1.2)
if len(t.n("text")) != 1: fail("unchanged text was resent: %d lines" % len(t.n("text")))
if len(kcalls()) < 2: fail("the text is not read again while subscribed: %r" % kcalls())
# Changed: sent again, this window only.
text(4242, "new output\n")
t.wait(lambda l: l.startswith("n text ") and "new output" in l)
# Another workspace: its windows only, the pid that is not a socket in the run dir and the symlink out of it never called.
open(sb + "/calls", "w").close()
t.send("n ws 12")
t.wait(lambda l: l.startswith("n text ") and "built ok" in l)
t.pump(0.8)
calls = kcalls()
if any("4242" in c or "4245" in c or "4247" in c for c in calls): fail("kitty called for the wrong window: %r" % calls)
if not any("kitty-4244" in c for c in calls): fail("no read of the shown workspace: %r" % calls)
for bad in ("n ws 99", "n ws x", "n ws 0", "n ws -1", "n ws 12; touch /tmp/x", "n ws"):
    t.send(bad)
t.pump(0.6)
mark = len(t.n("text"))
text(4244, "$ make\nbuilt ok\nagain\n")
t.wait(lambda l: l.startswith("n text ") and "again" in l)
# Typing fires no Hyprland event: the next poll alone must carry the typed prompt line, whole up to 120
# columns, within about one poll period (the sweep waits one period, not two).
typed = "lorty@arch ~/m2/hipurbia $ " + "z" * 150 + "   "
t0 = time.time()
text(4244, "$ make\nbuilt ok\nagain\n" + typed + "\n\n\n")
d = jn(t.wait(lambda l: l.startswith("n text ") and "lorty@arch" in l))
took = time.time() - t0
last = d["t"][0]["l"][-1]
if last != typed.rstrip()[:120]: fail("the typed line must be the last one, cut at 120, no trailing blanks: %r" % last)
if took > 0.5: fail("typing took %.2f s to reach the phone (poll is 0.3 s)" % took)
# The socket that is checked is the socket that is called: a symlink inside the run dir is followed once, by us.
open(sb + "/calls", "w").close()
open(sb + "/kitty-text/real.sock", "w").write("through the link\n")
t.send("n ws 14")
t.wait(lambda l: l.startswith("n text ") and "through the link" in l)
if not any(c == "kitty @ --to unix:%s get-text --extent screen" % os.path.realpath(sb + "/run/real.sock") for c in kcalls()): fail("the checked real path is not what is called: %r" % kcalls())
if any("kitty-4248" in c for c in kcalls()): fail("the unresolved path was called: %r" % kcalls())
# Off: nothing more is read.
t.send("n off"); time.sleep(0.8)
open(sb + "/calls", "w").close(); time.sleep(0.9)
if kcalls(): fail("kitty read with no subscriber: %r" % kcalls())
t.close()
for s in socks: s.close()
print("native feed ok")
PY

# L1: typed text reaches the phone fast. Against a fake kitty (a script, so every read costs a real process):
# keys from the pad (t/k) and a change in the last seconds poll at the fast rate, idle backs off to the slow
# one, a window that hangs does not stall the others, and text never waits behind older text: only the latest
# per window is written.
cat >"$sandbox/bin/kitty-lat" <<'FAKE'
#!/usr/bin/env bash
sock="${3#unix:}"
name="$(basename "$sock")"
printf '%s\n' "$name" >>"$KITTY_TEXT/../lat-calls"
[[ "$name" == *slow* ]] && sleep 3
[[ -f "$KITTY_TEXT/$name" ]] || exit 1
cat "$KITTY_TEXT/$name"
FAKE
chmod +x "$sandbox/bin/kitty-lat"
VIVAC_KITTY="$sandbox/bin/kitty-lat" VIVAC_PAD_TEXT_EVERY=1 python3 - "$tool" "$sandbox" <<'PY' || fail "typed text latency scenario failed (see above)"
import importlib.machinery, importlib.util, json, os, socket, sys, threading, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
sb = sys.argv[2]
def fail(m): print("FAIL: " + m); sys.exit(1)
texts = sb + "/kitty-text"
calls = sb + "/lat-calls"
open(calls, "w").close()
def put(name, body): open(texts + "/" + name, "w").write(body)
WIN = [{"address": "0x%x" % (0xe1 + i), "mapped": True, "workspace": {"id": 11, "name": "11"}, "class": "kitty", "title": t, "pid": 9100 + i}
       for i, t in enumerate(["slow", "one", "two"])]
pad.hypr_json = lambda *a: WIN if a == ("clients",) else ([{"name": "VIVAC-PHONE", "activeWorkspace": {"id": 11}}] if a == ("monitors",) else {})
pad.kitty_socket = lambda pid: sb + "/kitty-%s" % ("slow" if pid == 9100 else pid)
for n in ("kitty-slow", "kitty-9101", "kitty-9102"): put(n, "$ start\n")
class Fake:
    """A subscribed client that only records what the writer would send, and when."""
    def __init__(self): self.got = []
    def mk(self):
        a, b = socket.socketpair()
        self.c = pad.Client(a, ("x", 0), "t", None); self.peer = b; b.settimeout(0.01)
        self.t0 = time.monotonic()
        threading.Thread(target=self.drain, daemon=True).start()
        return self.c
    def drain(self):
        buf = b""
        while True:
            try: d = self.peer.recv(65536)
            except socket.timeout: continue
            except OSError: return
            if not d: return
            buf += d
            while b"\n" in buf:
                l, _, buf = buf.partition(b"\n")
                self.got.append((time.monotonic(), l.decode()))
    def wait(self, needle, since, limit=3.0):
        end = time.monotonic() + limit
        while time.monotonic() < end:
            for t, l in list(self.got):
                if t >= since and l.startswith("n text ") and needle in l: return t - since
            time.sleep(0.002)
        fail("%r never reached the phone within %.1f s" % (needle, limit))
pad.current_model = lambda: {"set": 11, "shown": 11, "focus": "", "ws": [{"id": 11, "windows": [{"a": w["address"], "c": "kitty", "t": w["title"]} for w in WIN]}]}
feed = pad.HyprFeed(); feed.run = lambda stop: None; feed.sess_loop = lambda stop: None
f = Fake(); c = f.mk(); feed.subscribe(c)
# Subscribing starts the feed writer lazily: the first lines go through it too.
time.sleep(3.4)  # the first text was a change (hot for 3 s); then it is idle: the slow rate
n0 = len(open(calls).read().split())
time.sleep(2.0)
idle = len(open(calls).read().split()) - n0
if idle > 9: fail("idle polling is not slow: %d reads of 3 windows in 2 s" % idle)
# 1. Keys from the pad: the change shows within the bound although the idle period is 1 s.
lat = []
for i in range(4):
    time.sleep(1.1)
    mark = "key%d" % i
    t0 = time.monotonic(); put("kitty-9101", "$ start\n$ " + mark + "\n"); feed.touch()
    lat.append(f.wait(mark, t0))
if max(lat) > 0.30: fail("typed text took up to %.3f s with the pad's keys (bound 0.30): %r" % (max(lat), lat))
# 2. Hot: right after a change, the next one (no keys) comes at the fast rate.
time.sleep(1.2)
put("kitty-9101", "$ start\nfirst\n"); t0 = time.monotonic(); f.wait("first", t0, 2.0)
lat2 = []
for i in range(5):
    time.sleep(0.4)
    mark = "hot%d" % i; t0 = time.monotonic(); put("kitty-9101", "$ start\n" + mark + "\n"); lat2.append(f.wait(mark, t0))
if max(lat2) > 0.30: fail("hot polling too slow: %r" % lat2)
# 3. A window that hangs (3 s) does not hold the others back.
time.sleep(0.5)
t0 = time.monotonic(); put("kitty-9102", "$ start\nunblocked\n"); feed.touch()
took = f.wait("unblocked", t0)
if took > 0.30: fail("a hanging window delayed the others: %.3f s" % took)
# 4. Back to the slow rate once nothing changes for a while.
time.sleep(3.6)
n0 = len(open(calls).read().split()); time.sleep(2.0)
idle = len(open(calls).read().split()) - n0
if idle > 9: fail("did not back off after the quiet: %d reads in 2 s" % idle)
feed.unsubscribe(c); time.sleep(0.5)
n0 = len(open(calls).read().split()); time.sleep(1.5)
if len(open(calls).read().split()) != n0: fail("kitty still read after the last unsubscribe")
# 5. Text never queues behind older text: a client whose socket is full gets only the latest per window.
pad.SEND_TIMEOUT = 10
a, b = socket.socketpair()
a.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 4096); b.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4096)
slow = pad.Client(a, ("x", 0), "t", None); slow.feed_on = True
slow.feed_put([b"n ws " + b"x" * 300000 + b"\n"])  # the writer is now stuck in send
time.sleep(0.3)
for i in range(6): slow.text_put({"0xe2": ["old %d" % i]})
slow.text_put({"0xe2": ["latest"], "0xe3": ["other"]})
got = b""
b.settimeout(0.5)
end = time.monotonic() + 4
while time.monotonic() < end and b"latest" not in got:
    try: d = b.recv(65536)
    except socket.timeout: continue
    if not d: break
    got += d
if b"latest" not in got: fail("the latest text never arrived")
if b"old" in got: fail("stale text was written: %r" % got[-200:])
if got.count(b"n text ") != 1 or b"other" not in got: fail("expected ONE merged text line: %d" % got.count(b"n text "))
slow.closed.set()
print("typed text latency ok: keys max %.3f, hot max %.3f, hanging window %.3f" % (max(lat), max(lat2), took))
PY

# L2: the pad's side of the link has TCP_NODELAY (a small line is not held back by Nagle + delayed ACK).
python3 - "$tool" <<'PY' || fail "TCP_NODELAY scenario failed (see above)"
import importlib.machinery, importlib.util, socket, sys, threading
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
srv = socket.socket(); srv.bind(("127.0.0.1", 0)); srv.listen(1)
cli = socket.create_connection(srv.getsockname()); conn, addr = srv.accept()
c = pad.Client(conn, addr, "tok", None)
threading.Thread(target=c.run, daemon=True).start()
cli.sendall(b"VIVAC-PAD 1 tok\n")
cli.settimeout(3)
if not cli.recv(100).startswith(b"OK"): print("FAIL: no OK"); sys.exit(1)
import time; time.sleep(0.2)
if not conn.getsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY): print("FAIL: TCP_NODELAY is off on the pad's socket"); sys.exit(1)
cli.close(); print("nodelay ok")
PY

# S-gate and W2: with the link off no a / i? / n on is served, and going off closes the
# pad sockets that were open (a hand "link off" is seen by the next watch tick).
python3 - "$port" "$tok" "$tool" "$sandbox" <<'PY' || fail "link-off gate scenario failed (see above)"
import socket, subprocess, sys, time
port, token, tool, sb = int(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4]
def fail(m): print("FAIL: " + m); sys.exit(1)
def pad():
    s = socket.create_connection(("127.0.0.1", port), 3)
    f = s.makefile("rwb", buffering=0)
    f.write(("VIVAC-PAD 1 %s\n" % token).encode())
    if not f.readline().startswith(b"OK"): fail("no OK")
    return s, f
s, f = pad()
f.write(b"n on\n")
s.settimeout(3)
if not f.readline().startswith(b"n caps "): fail("no caps before the snapshot")
if not f.readline().startswith(b"n snap "): fail("no snapshot before the link went off")
subprocess.run([tool, "link", "off"], check=True, stdout=subprocess.DEVNULL)
end, closed = time.time() + 4, False
while time.time() < end:
    try:
        d = s.recv(65536)
    except socket.timeout:
        continue
    except OSError:
        closed = True; break
    if not d: closed = True; break
if not closed: fail("the open pad socket survived the link going off")
open(sb + "/calls", "w").close()
s, f = pad(); s.settimeout(3)
f.write(b"a f 0xa1\ni? 0xa2\nn on\np\n")
got = [f.readline().decode().rstrip("\n") for _ in range(2)]
if sorted(got) != ["i 0xa2 none", "pong"]: fail("with the link off the pad answered %r" % got)
time.sleep(0.6)
if "win " in open(sb + "/calls").read(): fail("a window helper ran with the link off")
s.close()
subprocess.run([tool, "link", "on"], check=True, stdout=subprocess.DEVNULL)
print("link-off gate ok")
PY
sleep 0.6

# W3: an action that hangs does not stop the pad answering.
: >"$SLOWWIN"
python3 - "$port" "$tok" <<'PY' || fail "slow action blocked the reader"
import socket, sys, time
s = socket.create_connection(("127.0.0.1", int(sys.argv[1])), 3)
f = s.makefile("rwb", buffering=0)
f.write(("VIVAC-PAD 1 %s\n" % sys.argv[2]).encode()); f.readline()
s.settimeout(1)
f.write(b"a f 0xa1\np\n")
t = time.time()
if f.readline() != b"pong\n" or time.time() - t > 1: sys.exit("no pong while an action was running")
PY
rm -f "$SLOWWIN"

# W3: a half-open client (never reads) cannot freeze the feed: nothing is sent under
# FEED.lock, the stalled client is dropped after the send timeout and others go on.
python3 - "$tool" <<'PY' || fail "stalled feed client scenario failed"
import importlib.machinery, importlib.util, socket, sys, threading, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
pad.SEND_TIMEOUT = 1.0
pad.current_model = lambda: {"set": 11, "shown": 11, "focus": "", "ws": []}
feed = pad.HyprFeed()
feed.run = lambda stop: None
feed.sess_loop = lambda stop: None
def mk(tiny):
    a, b = socket.socketpair()
    if tiny:
        a.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 4096)
        b.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4096)
    c = pad.Client(a, ("x", 0), "t", None)
    return c, b
stuck, stuck_peer = mk(True)
good, good_peer = mk(False)
feed.subscribe(stuck); feed.subscribe(good)
big = b"n ws " + b"x" * 60000 + b"\n"
def burst():
    for _ in range(30):
        with feed.lock:
            feed.write(stuck, [big]); feed.write(good, [b"n meta {}\n"])
        time.sleep(0.01)
th = threading.Thread(target=burst, daemon=True); th.start(); th.join(2)
if th.is_alive(): fail("the feed blocked on a client that does not read")
for _ in range(10):
    if not feed.lock.acquire(timeout=0.3): fail("FEED.lock held while a client stalls")
    feed.lock.release(); time.sleep(0.1)
time.sleep(1.5)
with feed.lock:
    if stuck in feed.subs: fail("the stalled client was not dropped")
    if good not in feed.subs: fail("a healthy client was dropped")
good_peer.settimeout(2)
data = b""
while data.count(b"\n") < 31:
    d = good_peer.recv(65536)
    if not d: break
    data += d
if b"n meta {}" not in data: fail("the healthy client missed lines")
print("feed stall ok")
PY

# Hyprland restarted under the running service: its HYPRLAND_INSTANCE_SIGNATURE and WAYLAND_DISPLAY name dead
# sockets. hyprctl and socket2 follow the instance whose .socket.sock listens, wtype the live Wayland socket.
python3 - "$tool" "$sandbox" <<'PY' || fail "Hyprland restart scenario failed"
import importlib.machinery, importlib.util, json, os, socket, stat, sys
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
rt = os.path.join(sys.argv[2], "rt-hypr"); os.makedirs(os.path.join(rt, "hypr"))
def inst(sig, alive):
    d = os.path.join(rt, "hypr", sig); os.makedirs(d)
    s = socket.socket(socket.AF_UNIX); s.bind(os.path.join(d, ".socket.sock"))
    s2 = socket.socket(socket.AF_UNIX); s2.bind(os.path.join(d, ".socket2.sock"))
    if alive: s.listen(64); s2.listen(64); return s, s2
    s.close(); s2.close(); return None
old = inst("old_1", False); later = inst("zzz_dead", False); live = inst("live_2", True)
os.environ.update(XDG_RUNTIME_DIR=rt, HYPRLAND_INSTANCE_SIGNATURE="old_1")
got = pad.hypr_signature()
if got != "live_2": fail("stale signature kept: %r" % got)
if pad.hypr_socket2() != os.path.join(rt, "hypr", "live_2", ".socket2.sock"): fail("socket2 on the dead instance: %r" % pad.hypr_socket2())
os.environ["HYPRLAND_INSTANCE_SIGNATURE"] = "live_2"
if pad.hypr_signature() != "live_2": fail("a live signature must stay")
os.environ["HYPRLAND_INSTANCE_SIGNATURE"] = "old_1"
fake = os.path.join(sys.argv[2], "bin", "hyprctl-sig")
open(fake, "w").write('#!/usr/bin/env bash\nprintf \'{"sig":"%s"}\\n\' "$HYPRLAND_INSTANCE_SIGNATURE"\n')
os.chmod(fake, 0o755)
pad.HYPRCTL = fake
if (pad.hypr_json("version") or {}).get("sig") != "live_2": fail("hyprctl ran with the dead signature: %r" % pad.hypr_json("version"))
live[0].close(); live[1].close()
os.environ["HYPRLAND_INSTANCE_SIGNATURE"] = "old_1"
if pad.hypr_signature() != "old_1": fail("with no live instance the value must be left alone")
# wtype's Wayland socket
deadw = socket.socket(socket.AF_UNIX); deadw.bind(os.path.join(rt, "wayland-1")); deadw.close()
livew = socket.socket(socket.AF_UNIX); livew.bind(os.path.join(rt, "wayland-2")); livew.listen(64)
os.environ["WAYLAND_DISPLAY"] = "wayland-1"
if pad.wayland_env().get("WAYLAND_DISPLAY") != "wayland-2": fail("wtype would use the dead Wayland socket: %r" % pad.wayland_env().get("WAYLAND_DISPLAY"))
if pad.hypr_env().get("WAYLAND_DISPLAY") != "wayland-2": fail("vivac-pc-windows (grim) would get the dead Wayland socket")
print("hyprland restart ok")
PY

# A session the phone opened stops at Claude's trust dialog: the feed accepts it for that folder only, once,
# for a minute at most.
python3 - "$tool" <<'PY' || fail "trust dialog scenario failed"
import importlib.machinery, importlib.util, sys, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
if pad.AGENTS is None: fail("agents module not loaded")
pad.link_is_off = lambda: False
pad.hypr_json = lambda *a: []
class Scan:
    def scan(self, clients): return [{"w": "0xa1:3", "agent": "claude"}, {"w": "0xb2:4", "agent": "codex"}]
calls = []
pad.AGENTS.resolve = lambda w, clients, sock, kitty=None, need_agent=True: w
pad.AGENTS.accept_trust = lambda target, folder: calls.append((target, folder)) or target == "0xa1:3"
feed = pad.HyprFeed()
feed.scanner = Scan()
feed.subs.append(type("C", (), {"sess_sent": None, "rest_sent": None, "rest_at": 0.0, "pin": None, "view_sent": None, "views": {}})())
feed.write = lambda c, lines: None
feed.sess_tick()
if calls: fail("nothing expected, nothing accepted: %r" % calls)
feed.expect_trust("/home/u/proj")
feed.sess_tick()
if calls != [("0xa1:3", "/home/u/proj")]: fail("only claude windows, for that folder: %r" % calls)
feed.sess_tick()
if len(calls) != 1: fail("accepted once, then forgotten: %r" % calls)
feed.expect_trust("/home/u/proj"); feed.trust = ("/home/u/proj", time.monotonic() - 1)
calls.clear(); feed.sess_tick()
if calls: fail("an expired wait must not accept: %r" % calls)
print("trust ok")
PY

# Saved sessions and power from the phone: h snaps lists the photos (no paths, an index), h save takes one,
# h load N restores the Nth listed, h power VERB saves first (off, reboot) and asks systemctl, only for what
# logind allows. Fakes only: nothing here may reach the real sesiones or systemctl.
python3 - "$tool" "$sandbox" <<'PY' || fail "sessions and power scenario failed"
import importlib.machinery, importlib.util, json, os, socket, sys, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
sb = sys.argv[2]; log = os.path.join(sb, "host-calls"); open(log, "w").close()
def fake(name, body):
    path = os.path.join(sb, "bin", name)
    open(path, "w").write("#!/usr/bin/env bash\nprintf '%s %s\\n' " + name + " \"$*\" >>" + log + "\n" + body)
    os.chmod(path, 0o755); return path
LIST = [{"path": "/home/u/.sesiones/sesion-1.json", "file": "sesion-1.json", "fecha": "2026-12-21T23:26:46", "kind": "manual", "windows": 6, "previous_boot": False, "default": True},
        {"path": "/home/u/.sesiones/auto-2.json", "file": "auto-2.json", "fecha": "2026-12-21T20:00:00", "kind": "auto", "windows": 3, "previous_boot": True, "default": False}]
pad.SESIONES = fake("sesiones", "[[ $1 == lista ]] && printf '%s\\n' '" + json.dumps(LIST) + "'\nexit 0\n")
pad.SYSTEMCTL = fake("systemctl", "exit 0\n")
pad.BUSCTL = fake("busctl", '[[ "$*" == *CanHibernate* ]] && { echo \'s "na"\'; exit 0; }\necho \'s "yes"\'\n')
pad.link_is_off = lambda: False
caps = pad.caps()
if caps.get("power") != ["off", "reboot", "suspend"] or caps.get("snaps") != 1: fail("caps: %r" % caps)
a, b = socket.socketpair(); b.settimeout(5)
c = pad.Client(a, ("x", 0), "t", None)
f = b.makefile("rb")
def calls(): return open(log).read().splitlines()
def wait(pred, what):
    end = time.time() + 5
    while time.time() < end:
        if pred(): return
        time.sleep(0.05)
    fail(what + ": %r" % calls())
c.handle("h snaps")
line = f.readline()
if not line.startswith(b"n snaps "): fail("no n snaps: %r" % line)
msg = json.loads(line[8:]); got = msg["s"]
if msg.get("power") != ["off", "reboot", "suspend"]: fail("n snaps must carry the power words: %r" % msg)
if [x["i"] for x in got] != [0, 1] or "path" in got[0] or got[0]["windows"] != 6 or got[1]["kind"] != "auto" or got[0]["default"] is not True:
    fail("snaps: %r" % got)
c.handle("h load 1")
wait(lambda: "sesiones restaurar --foto /home/u/.sesiones/auto-2.json" in calls(), "load 1 must restore the second photo")
open(log, "w").close()
for bad in ("h load 9", "h load -1", "h load ../x", "h load 01", "h power hibernate", "h power halt", "h nope"):
    c.handle(bad)
time.sleep(0.5)
if [l for l in calls() if not l.startswith("busctl")]: fail("refused lines ran something: %r" % calls())
c.handle("h save")
wait(lambda: "sesiones guardar" in calls(), "save")
line = f.readline()
if not line.startswith(b"n snaps "): fail("save must send the list again: %r" % line)
open(log, "w").close()
c.handle("h power reboot")
wait(lambda: "systemctl reboot" in calls(), "reboot")
cl = [l for l in calls() if not l.startswith("busctl")]
if cl[:1] != ["sesiones guardar"] or cl.index("systemctl reboot") < 1: fail("reboot must save first: %r" % cl)
open(log, "w").close()
c.handle("h power suspend")
wait(lambda: "systemctl suspend" in calls(), "suspend")
pad.link_is_off = lambda: True
open(log, "w").close()
c.handle("h power off"); c.handle("h save")
time.sleep(0.5)
if [l for l in calls() if not l.startswith("busctl")]: fail("link off: nothing may run: %r" % calls())
print("sessions and power ok")
PY

# TV mode from another house: h tele asks modo-tele whether it is on, h tele on runs "modo-tele fuera" (no TV
# check: nobody is in the living room), h tele off undoes it; each answers n tele {"on": bool}. Fakes only.
python3 - "$tool" "$sandbox" <<'PY' || fail "tv mode scenario failed"
import importlib.machinery, importlib.util, json, os, socket, sys, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
sb = sys.argv[2]; log = os.path.join(sb, "tele-calls"); flag = os.path.join(sb, "tele-on"); open(log, "w").close()
tele = os.path.join(sb, "bin", "modo-tele")
open(tele, "w").write("""#!/usr/bin/env bash
printf 'modo-tele %%s\\n' "$*" >>%s
case "$1" in
fuera) touch %s ;;
off) rm -f %s ;;
status) [[ -e %s ]] && echo on || echo off ;;
*) exit 2 ;;
esac
""" % (log, flag, flag, flag))
os.chmod(tele, 0o755)
pad.BUSCTL = "/bin/false"
pad.link_is_off = lambda: False
pad.MODO_TELE = None
if "tele" in pad.caps(): fail("no modo-tele here: caps must not offer it: %r" % pad.caps())
a, b = socket.socketpair(); b.settimeout(5)
c = pad.Client(a, ("x", 0), "t", None)
f = b.makefile("rb")
def calls(): return open(log).read().splitlines()
def answer(what):
    line = f.readline()
    if not line.startswith(b"n tele "): fail("%s: no n tele: %r" % (what, line))
    return json.loads(line[7:])
c.handle("h tele on")
time.sleep(0.3)
if calls(): fail("without modo-tele nothing may run: %r" % calls())
pad.MODO_TELE = tele
if pad.caps().get("tele") != 1: fail("caps must offer tele: %r" % pad.caps())
c.handle("h tele")
if answer("status") != {"on": False}: fail("h tele must say it is off")
c.handle("h tele on")
if answer("on") != {"on": True}: fail("h tele on must turn it on")
if "modo-tele fuera" not in calls(): fail("h tele on must run modo-tele fuera: %r" % calls())
c.handle("h tele off")
if answer("off") != {"on": False}: fail("h tele off must turn it off")
if "modo-tele off" not in calls(): fail("h tele off must run modo-tele off: %r" % calls())
open(log, "w").close()
for bad in ("h tele play", "h tele on now", "h tele fuera", "h tele status"):
    c.handle(bad)
pad.link_is_off = lambda: True
c.handle("h tele on"); c.handle("h tele")
time.sleep(0.5)
if calls(): fail("refused lines or a closed link ran something: %r" % calls())
# The box hangs up as soon as it sees Sunshine: the answer then has nobody to go to, and that is no error.
pad.link_is_off = lambda: False
a.close()
try: c.tele(None)
except Exception as e: fail("a client that left must not break the answer: %r" % e)
print("tv mode ok")
PY

# The games this computer publishes, for the box: h games lists them (title and the number Moonlight starts each
# by, never a path), h cover N sends that one's cover, made small, as base64. Fakes only.
python3 - "$tool" "$sandbox" <<'PY' || fail "games scenario failed"
import base64, importlib.machinery, importlib.util, json, os, socket, sys, time
loader = importlib.machinery.SourceFileLoader("pad", sys.argv[1])
spec = importlib.util.spec_from_loader("pad", loader)
pad = importlib.util.module_from_spec(spec); loader.exec_module(pad)
def fail(m): print("FAIL: " + m); sys.exit(1)
sb = sys.argv[2]; log = os.path.join(sb, "games-calls"); open(log, "w").close()
def fake(name, body):
    path = os.path.join(sb, "bin", name)
    open(path, "w").write("#!/usr/bin/env bash\nprintf '%s %s\\n' " + name + " \"$*\" >>" + log + "\n" + body)
    os.chmod(path, 0o755); return path
LIST = [{"title": "Pantalla TELE", "id": "1863710297", "image": "/covers/vivac.png"},
        {"title": "NieR Replicant", "id": "1141555438", "image": "/covers/steam-1113560.png"}]
games = fake("modo-tele-games", "printf '%s\\n' '" + json.dumps(LIST) + "'\n")
pad.MAGICK = fake("magick", "printf 'WEBP-of-%s' \"$1\"\n")
pad.BUSCTL = "/bin/false"
pad.link_is_off = lambda: False
pad.MODO_TELE_GAMES = None
if "games" in pad.caps(): fail("no modo-tele-games here: caps must not offer it")
pad.MODO_TELE_GAMES = games
pad.SUNSHINE_CONF = os.path.join(sb, "no-sunshine.conf")
if pad.caps().get("games") != 1: fail("caps must offer games: %r" % pad.caps())
a, b = socket.socketpair(); b.settimeout(5)
c = pad.Client(a, ("x", 0), "t", None)
f = b.makefile("rb")
def calls(): return open(log).read().splitlines()
def answer(kind):
    line = f.readline()
    if not line.startswith(b"n " + kind + b" "): fail("no n %s: %r" % (kind.decode(), line[:80]))
    return json.loads(line[len(kind) + 3:])
c.handle("h cover 1863710297")
time.sleep(0.3)
if any(l.startswith("magick") for l in calls()): fail("a cover nobody was offered must not be made: %r" % calls())
c.handle("h games")
got = answer(b"games")
if got != {"g": [{"t": "Pantalla TELE", "id": "1863710297"}, {"t": "NieR Replicant", "id": "1141555438"}]}:
    fail("games: %r" % got)
c.handle("h cover 1141555438")
got = answer(b"cover")
if got.get("id") != "1141555438" or base64.b64decode(got.get("d", "")) != b"WEBP-of-/covers/steam-1113560.png":
    fail("cover: %r" % got)
# the name Sunshine goes by, when its settings say one: what Moonlight on the phone knows this computer as
pad.SUNSHINE_CONF = os.path.join(sb, "sunshine.conf")
open(pad.SUNSHINE_CONF, "w").write("# mine\nport = 47989\nsunshine_name = Arch Box \nencoder = nvenc\n")
c.handle("h games")
got = answer(b"games")
if got.get("host") != "Arch Box" or len(got["g"]) != 2: fail("games with the host's name: %r" % got)
open(pad.SUNSHINE_CONF, "w").write("sunshine_name = " + "x" * 200 + "\n")
c.handle("h games")
if "host" in answer(b"games"): fail("a name that long is no name")
# a game that can not be played now goes with what blocks it ("b") and the detail ("w"), both cut to size;
# a reason that is no text blocks nothing, and a detail alone is not sent
BLOCKED = [dict(LIST[0], blocked=7, why="no reason"), dict(LIST[1], blocked="Falta aceptar la licencia", why="Steam espera."),
           {"title": "Largo", "id": "900005", "image": "/covers/5.png", "blocked": "b" * 200, "why": "w" * 2000},
           {"title": "Sin detalle", "id": "900006", "image": "/covers/6.png", "blocked": "El disco no está enchufado"}]
fake("modo-tele-games", "printf '%s\\n' '" + json.dumps(BLOCKED) + "'\n")
open(pad.SUNSHINE_CONF, "w").write("")
c.handle("h games")
got = answer(b"games")
want = [{"t": "Pantalla TELE", "id": "1863710297"},
        {"t": "NieR Replicant", "id": "1141555438", "b": "Falta aceptar la licencia", "w": "Steam espera."},
        {"t": "Largo", "id": "900005", "b": "b" * 60, "w": "w" * 400},
        {"t": "Sin detalle", "id": "900006", "b": "El disco no está enchufado"}]
if got != {"g": want}: fail("blocked games: %r" % got)
open(log, "w").close()
for bad in ("h cover 5", "h cover ../x", "h cover", "h cover 1141555438 x", "h games all"):
    c.handle(bad)
pad.link_is_off = lambda: True
c.handle("h games"); c.handle("h cover 1141555438")
time.sleep(0.5)
if calls(): fail("refused lines or a closed link ran something: %r" % calls())
print("games ok")
PY

kill -0 "$server" 2>/dev/null || fail "server died"
echo "ok: vivac-pc-pad"
