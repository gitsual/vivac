#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The phone's sessions page, PC side (vivac-pc-pad + vivac-pc-agents), against a fake kitty
# (logs argv and stdin, serves `@ ls` and `get-text --match` from files) and a fake hyprctl.
# Checks the wire: n caps, n snap, n sess in that order; sessions on every desktop; polling only
# while subscribed; n pin / n term. Nothing touches the live machine.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
bin="$repo_root/dotfiles/bridge/.local/bin"
tool="$bin/vivac-pc-pad"
fixtures="$repo_root/tests/fixtures/pc-agents"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-sessions.XXXXXX")"
server=""
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
mkdir -p "$sandbox/bin" "$sandbox/run" "$sandbox/hypr" "$sandbox/fk" "$sandbox/home/proj"
cat >"$sandbox/bin/adb" <<'FAKE'
#!/usr/bin/env bash
[[ "$*" == devices ]] && printf 'List of devices attached\n'
exit 0
FAKE
cat >"$sandbox/bin/hyprctl-fake" <<'FAKE'
#!/usr/bin/env bash
case "$*" in
'-j clients') cat "$HYPR_STATE/clients.json" ;;
'-j monitors') cat "$HYPR_STATE/monitors.json" ;;
'-j activewindow') cat "$HYPR_STATE/active.json" ;;
*) exit 2 ;;
esac
FAKE
cat >"$sandbox/bin/kitty-fake" <<'FAKE'
#!/usr/bin/env bash
# kitty @ --to unix:SOCK VERB ...: logs argv (and stdin of send-text as base64), serves files from $FK.
sock="${3#unix:}"
name="$(basename "$sock")"
printf 'kitty %s\n' "$*" >>"$CALLS"
case "$4" in
ls)
	[[ -f "$FK/$name.ls" ]] || exit 1
	cat "$FK/$name.ls"
	;;
get-text)
	all="$*"
	id="${all##*--match id:}"
	id="${id%% *}"
	[[ -f "$FK/$name.$id.txt" ]] || exit 1
	cat "$FK/$name.$id.txt"
	;;
send-text) printf 'stdin %s\n' "$(base64 -w0)" >>"$CALLS" ;;
send-key) ;;
*) exit 2 ;;
esac
FAKE
chmod +x "$sandbox/bin"/*
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export HYPR_STATE="$sandbox/hypr" FK="$sandbox/fk" CALLS="$sandbox/calls" HOME="$sandbox/home"
export HYPRCTL="$sandbox/bin/hyprctl-fake" VIVAC_KITTY="$sandbox/bin/kitty-fake" ADB="$sandbox/bin/adb"
export XDG_RUNTIME_DIR="$sandbox/run" XDG_STATE_HOME="$sandbox/state" HYPRLAND_INSTANCE_SIGNATURE=fakesig
export VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1 VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=30
export VIVAC_PAD_SESS_EVERY=0.4 VIVAC_PAD_SESS_FAST=0.15 VIVAC_PAD_TEXT_EVERY=0.3
screen_port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export VIVAC_SCREEN_PORT="$screen_port" VIVAC_SCREEN_BIND=127.0.0.1 VIVAC_PHONE_SCREEN=/bin/true
: >"$CALLS"
: >"$VIVAC_PAD_SINK"
tok="$("$tool" token)"
"$tool" serve 2>"$sandbox/serve.log" &
server=$!

server_log="$sandbox/serve.log"
python3 -I - "$port" "$tok" "$sandbox" "$fixtures" "$bin" "$tool" <<'PY' || { cat "$server_log" >&2; fail "sessions scenario failed (see above)"; }
import base64, glob, importlib.machinery, importlib.util, json, os, re, socket, subprocess, sys, time
port, token, sb, fx, bindir, tool = int(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5], sys.argv[6]
home = sb + "/home"
def fail(m):
    print("FAIL: " + m); print("last calls: %r" % open(sb + "/calls").read().splitlines()[-6:]); sys.exit(1)
def fixture(name): return open("%s/%s.txt" % (fx, name), encoding="utf-8").read()
def put(path, body): open(path + ".tmp", "w", encoding="utf-8").write(body); os.replace(path + ".tmp", path)
def screen(pid, kid, body): put("%s/fk/kitty-%d.%d.txt" % (sb, pid, kid), body)
def calls(): return open(sb + "/calls").read().splitlines()
def kcalls(verb): return [c for c in calls() if c.startswith("kitty ") and (" %s " % verb) in c + " "]
def win(i, fg, cwd=None, title="t"):
    cwd = cwd or home + "/proj"
    return {"id": i, "title": title + str(i), "pid": 100 + i, "cwd": cwd, "cmdline": ["/bin/bash"],
            "foreground_processes": [{"pid": 200 + i, "cwd": cwd, "cmdline": fg}]}
CLAUDE = ["claude", "--permission-mode", "bypassPermissions"]
def ls(pid, *wins): put("%s/fk/kitty-%d.ls" % (sb, pid), json.dumps([{"id": 1, "tabs": [{"id": 1, "windows": list(wins)}]}]))
def clients(*rows):
    put(sb + "/hypr/clients.json", json.dumps([{"address": a, "mapped": True, "workspace": {"id": w, "name": str(w)},
        "class": c, "title": "x", "pid": p} for a, w, c, p in rows]))
put(sb + "/hypr/monitors.json", json.dumps([{"name": "VIVAC-PHONE", "activeWorkspace": {"id": 13}}]))
put(sb + "/hypr/active.json", "{}")
socks = []
for pid in (7001, 7003, 7004):
    s = socket.socket(socket.AF_UNIX); s.bind("%s/run/kitty-%d" % (sb, pid)); socks.append(s)
# 0xa1 (desktop 11): window 1 idle, window 2 at a permission prompt; 0xa3 (desktop 3): working; 0xa4 (desktop 1): a shell
clients(("0xa1", 11, "kitty", 7001), ("0xa3", 3, "kitty", 7003), ("0xa4", 1, "kitty", 7004), ("0xa5", 12, "firefox", 7005))
ls(7001, win(1, CLAUDE), win(2, CLAUDE))
ls(7003, win(1, CLAUDE, home + "/other"))
ls(7004, win(1, ["/bin/bash"]))
screen(7001, 1, fixture("claude-idle")); screen(7001, 2, fixture("claude-bash-permission"))
screen(7003, 1, fixture("claude-working")); screen(7004, 1, "$ ls\nfile\n$ ")

for _ in range(50):
    try: socket.create_connection(("127.0.0.1", port), 0.2).close(); break
    except OSError: time.sleep(0.1)

class Pad:
    def __init__(self):
        self.s = socket.create_connection(("127.0.0.1", port), 3)
        self.f = self.s.makefile("rwb", buffering=0)
        self.f.write(("VIVAC-PAD 1 %s\n" % token).encode())
        if not self.f.readline().startswith(b"OK"): fail("no OK")
        self.s.settimeout(0.05); self.buf = b""; self.lines = []
    def send(self, l): self.f.write((l + "\n").encode())
    def pump(self, secs):
        end = time.time() + secs
        while time.time() < end:
            try: d = self.s.recv(65536)
            except socket.timeout: continue
            if not d: return
            self.buf += d
            while b"\n" in self.buf:
                h, _, self.buf = self.buf.partition(b"\n"); self.lines.append(h.decode())
    def wait(self, pred, secs=4):
        end = time.time() + secs
        while time.time() < end:
            for l in self.lines:
                if pred(l): return l
            self.pump(0.1)
        fail("timed out; got %r" % [l[:70] for l in self.lines])
    def kind(self, k): return [l for l in self.lines if l.startswith("n %s " % k)]
def jn(l): return json.loads(l.split(" ", 2)[2])

# 1. nothing runs, and nothing is sent, before n on
a = Pad(); a.pump(0.8)
if a.lines: fail("unsolicited lines before n on: %r" % a.lines)
if [c for c in calls() if c.startswith("kitty ")]: fail("kitty was called before any n on: %r" % calls()[:3])

# 2. n on: caps, then snap, then sess
a.send("n on")
a.wait(lambda l: l.startswith("n sess "))
kinds = [l.split(" ", 2)[1] for l in a.lines]
if kinds[:3] != ["caps", "snap", "sess"]: fail("order after n on: %r" % kinds)
caps = jn(a.lines[0])
if caps != {"v": 1, "sess": 1, "send": 1, "dirs": 0, "launch": []}: fail("caps: %r" % caps)
sess = jn(a.kind("sess")[0])["s"]
by = {x["w"]: x for x in sess}
if sorted(by) != ["0xa1:1", "0xa1:2", "0xa3:1"]: fail("sessions (shell and non-kitty must be absent): %r" % sorted(by))
if by["0xa1:1"]["state"] != "turn" or by["0xa1:2"]["state"] != "needs" or by["0xa3:1"]["state"] != "working": fail("states: %r" % {k: v["state"] for k, v in by.items()})
if (by["0xa3:1"]["ws"], by["0xa3:1"]["a"], by["0xa3:1"]["agent"]) != (3, "0xa3", "claude"): fail("a session outside the phone's set: %r" % by["0xa3:1"])
if by["0xa3:1"]["dir"] != "~/other" or by["0xa1:1"]["dir"] != "~/proj": fail("dir labels: %r %r" % (by["0xa1:1"]["dir"], by["0xa3:1"]["dir"]))
ask = by["0xa1:2"]["ask"]
if [o["k"] for o in ask["opts"]] != ["1", "2", "3"] or "ask" in by["0xa1:1"]: fail("ask: %r" % ask)
if len(a.kind("sess")[0].encode()) > 16 * 1024: fail("n sess over 16 KB")

# 3. a second identical tick sends nothing; a change sends one line
a.pump(1.5)
if len(a.kind("sess")) != 1: fail("an unchanged tick sent %d sess lines" % len(a.kind("sess")))
screen(7001, 1, fixture("claude-working"))
a.wait(lambda l: l.startswith("n sess ") and l != a.kind("sess")[0])
if {x["w"]: x["state"] for x in jn(a.kind("sess")[-1])["s"]}["0xa1:1"] != "working": fail("the change did not reach the phone")

# 4. n pin: n term for that window (any desktop, agent or not), stopping on n pin -
a.send("n pin 0xdead:9"); a.pump(0.8)
if a.kind("term"): fail("an unknown window was pinned")
a.send("n pin 0xa4:1")
t = jn(a.wait(lambda l: l.startswith("n term ")))
if t["w"] != "0xa4:1" or t["l"] != ["$ ls", "file", "$"]: fail("term for a shell window: %r" % t)
a.send("n pin 0xa1:2")
t = jn(a.wait(lambda l: l.startswith("n term ") and '"0xa1:2"' in l))
if len(t["l"]) > 40 or any(len(x) > 160 for x in t["l"]) or len(json.dumps(t).encode()) > 8192 + 64: fail("term limits")
if not any("Do you want to proceed?" in x for x in t["l"]): fail("term text: %r" % t["l"])
a.send("n pin -"); a.pump(0.5); n = len(a.kind("term")); a.pump(1.0)
if len(a.kind("term")) != n: fail("n term kept coming after n pin -")

# 7. n off: no more reads; the same for a pad that never said n on
a.send("n off"); a.pump(0.6); open(sb + "/calls", "w").close()
a.pump(1.2)
if [c for c in calls() if " get-text " in c or " ls" in c]: fail("kitty polled after n off: %r" % calls()[:3])
a.send("n pin 0xa1:2"); a.pump(0.8)
if len(a.kind("term")) != n: fail("n term after n off")

# 8. the link off: nothing runs
subprocess.run([tool, "link", "off"], check=True, stdout=subprocess.DEVNULL)
time.sleep(0.5); open(sb + "/calls", "w").close()
q = Pad()
q.send("n pin 0xa1:1"); q.pump(0.8)
if calls(): fail("a verb ran with the link off: %r" % calls())
subprocess.run([tool, "link", "on"], check=True, stdout=subprocess.DEVNULL)
print("sessions ok")
PY
kill -0 "$server" 2>/dev/null || fail "server died"
echo "ok: pc sessions"
