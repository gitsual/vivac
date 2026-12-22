#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The phone's sessions page, PC side (vivac-pc-pad + vivac-pc-agents), against a fake kitty
# (logs argv and stdin, serves `@ ls` and `get-text --match` from files) and a fake hyprctl.
# Checks the wire: n caps, n snap, n sess in that order; sessions on every desktop; polling only
# while subscribed; n pin / n term; and the targeted verbs s k and s t, which re-resolve the
# window and re-read the screen before a key is sent. Nothing touches the live machine.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
bin="$repo_root/dotfiles/bridge/.local/bin"
tool="$bin/vivac-pc-pad"
fixtures="$repo_root/tests/data/pc-agents"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-sessions.XXXXXX")"
server=""
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
mkdir -p "$sandbox/bin" "$sandbox/run" "$sandbox/hypr" "$sandbox/fk" "$sandbox/userhome/proj"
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
cat >"$sandbox/bin/stt" <<'FAKE'
#!/usr/bin/env bash
# The last argument is the WAV path: log its size, wait as long as $FK/stt-sleep says, print a sentence.
printf 'stt %s\n' "$(stat -c %s "${*: -1}")" >>"$CALLS"
sleep "$(cat "$FK/stt-sleep" 2>/dev/null || echo 0.8)"
printf '  hola   desde la voz\n'
FAKE
printf '#!/usr/bin/env bash\n' | tee "$sandbox/bin/claude" "$sandbox/bin/codex" >/dev/null
chmod +x "$sandbox/bin"/*
mkdir -p "$sandbox/userhome/other" "$sandbox/userhome/extra" "$sandbox/userhome/zzz" "$sandbox/userhome/.config/vivac"
ln -s /usr "$sandbox/userhome/escape"
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export HYPR_STATE="$sandbox/hypr" FK="$sandbox/fk" CALLS="$sandbox/calls" HOME="$sandbox/userhome"
export HYPRCTL="$sandbox/bin/hyprctl-fake" VIVAC_KITTY="$sandbox/bin/kitty-fake" ADB="$sandbox/bin/adb"
export XDG_RUNTIME_DIR="$sandbox/run" XDG_STATE_HOME="$sandbox/state" HYPRLAND_INSTANCE_SIGNATURE=fakesig
export VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1 VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=30
export PATH="$sandbox/bin:$PATH" VIVAC_PAD_LAUNCH_EVERY=1.5
export VIVAC_PAD_STT="$sandbox/bin/stt" VIVAC_PAD_LISTEN_MAX=1.5
export VIVAC_PAD_SESS_EVERY=0.4 VIVAC_PAD_SESS_FAST=0.15 VIVAC_PAD_TEXT_EVERY=0.3
screen_port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export VIVAC_SCREEN_PORT="$screen_port" VIVAC_SCREEN_BIND=127.0.0.1 VIVAC_PHONE_SCREEN=/bin/true
: >"$CALLS"
: >"$VIVAC_PAD_SINK"
tok="$("$tool" token)"
"$tool" serve 2>"$sandbox/serve.log" &
server=$!

server_log="$sandbox/serve.log"
python3 -I - "$port" "$tok" "$sandbox" "$fixtures" "$bin" "$tool" "$server" <<'PY' || { cat "$server_log" >&2; fail "sessions scenario failed (see above)"; }
import base64, glob, importlib.machinery, importlib.util, json, os, re, socket, subprocess, sys, time
port, token, sb, fx, bindir, tool = int(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5], sys.argv[6]
home = sb + "/userhome"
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
            except OSError: return  # the pad closed the connection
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
    def wait_after(self, n0, pred, secs=4):
        """Like wait, but only among the lines that arrived after the first n0."""
        end = time.time() + secs
        while time.time() < end:
            for l in self.lines[n0:]:
                if pred(l): return l
            self.pump(0.1)
        fail("timed out after line %d; got %r" % (n0, [l[:70] for l in self.lines[n0:]]))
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
power = caps.pop("power", None)
if caps != {"v": 1, "sess": 1, "send": 1, "dirs": 1, "edit": 1, "launch": ["claude", "codex"], "snaps": 1, "hist": 1, "mode": 1, "model": 1}: fail("caps: %r" % caps)
if not isinstance(power, list) or not set(power) <= {"off", "reboot", "suspend"}: fail("caps power: %r" % power)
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
# a wide window (a maximised kitty is over 200 columns) reaches the phone whole: the phone wraps it, nothing is lost
wide = "w" * 205 + " end"
screen(7004, 1, "$ ls\n%s\n$ " % wide)
t = jn(a.wait(lambda l: l.startswith("n term ") and " end" in l))
if wide not in t["l"]: fail("a wide line was cut: %r" % [len(x) for x in t["l"]])
a.send("n pin 0xa1:2")
t = jn(a.wait(lambda l: l.startswith("n term ") and '"0xa1:2"' in l))
if len(t["l"]) > 40 or any(len(x) > 320 for x in t["l"]) or len(json.dumps(t).encode()) > 16384 + 64: fail("term limits")
if not any("Do you want to proceed?" in x for x in t["l"]): fail("term text: %r" % t["l"])
if "in" in t: fail("a permission screen has no input: %r" % t.get("in"))
# an idle claude: the output without the box and token count, the typed prompt as "in", the status rows as "foot"
screen(7001, 1, fixture("claude-idle"))
a.send("n pin 0xa1:1")
t = jn(a.wait(lambda l: l.startswith("n term ") and '"0xa1:1"' in l and '"in"' in l))
if t["in"] != "" or not any("Opus 5.5" in x for x in t["foot"]): fail("input/foot: %r" % {k: t[k] for k in ("in", "foot")})
if any("tokens" in x or x.startswith("\u2500\u2500\u2500") or x.startswith("\u276f") for x in t["l"]): fail("chrome left in the output: %r" % t["l"][-3:])
if t.get("mode") != "bypass": fail("the footer's mode: %r" % t.get("mode"))
# 4b. n hist: the conversation of a pinned claude, from its transcript; first all of it, then only what is new
os.makedirs(home + "/.claude/sessions", exist_ok=True); os.makedirs(home + "/.claude/projects/p", exist_ok=True)
sid = "3f1b4f8c-0f99-47db-b8e2-14d3b9845f26"
json.dump({"pid": 201, "sessionId": sid, "cwd": home + "/proj"}, open(home + "/.claude/sessions/201.json", "w"))
log = home + "/.claude/projects/p/%s.jsonl" % sid
def say(uid, role, text):
    c = text if role == "user" else [{"type": "text", "text": text}]
    open(log, "a").write(json.dumps({"type": role, "uuid": uid + "-0", "message": {"role": role, "content": c}}) + "\n")
say("aaaa0001", "user", "hola"); say("aaaa0002", "assistant", "buenas")
h = jn(a.wait(lambda l: l.startswith("n hist ")))
if h != {"w": "0xa1:1", "all": [{"id": "aaaa0001", "r": "u", "t": "hola"}, {"id": "aaaa0002", "r": "a", "t": "buenas"}]}: fail("n hist all: %r" % h)
n0 = len(a.lines)
say("aaaa0003", "user", "otra")
h = jn(a.wait_after(n0, lambda l: l.startswith("n hist ")))
if h != {"w": "0xa1:1", "add": [{"id": "aaaa0003", "r": "u", "t": "otra"}]}: fail("n hist add: %r" % h)
a.pump(1.0)
if len(a.kind("hist")) != 2: fail("an unchanged transcript was sent again: %d" % len(a.kind("hist")))
# 4c. s m: shift+tab until the footer shows that mode; a mode it does not know presses nothing
k0 = len(kcalls("send-key"))
a.send("s m 0xa1:1 nonsense"); a.send("s m 0xdead:1 plan"); a.pump(0.8)
if len(kcalls("send-key")) != k0: fail("a bad s m pressed a key")
a.send("s m 0xa1:1 bypass"); a.pump(0.8)
if len(kcalls("send-key")) != k0: fail("already in that mode, yet a key was pressed")
a.send("s m 0xa1:1 plan"); a.pump(3.0)
sent = kcalls("send-key")[k0:]
if not sent or any(not c.endswith("send-key --match id:1 shift+tab") or "kitty-7001" not in c for c in sent): fail("s m keys: %r" % sent)
if len(sent) > 5: fail("s m pressed more than one round: %d" % len(sent))
# 4d. the model: read off the status row; s model only names a model this phone was offered; s models opens /model
t = jn(a.kind("term")[-1]) if '"0xa1:1"' in a.kind("term")[-1] else jn(a.wait(lambda l: l.startswith("n term ") and '"0xa1:1"' in l))
if (t.get("model"), t.get("ctx")) != ("Opus 5.5", 80): fail("model and context: %r" % {k: t.get(k) for k in ("model", "ctx")})
# while Claude works there is no idle box, yet the status row still says the model and the context
busy = "\n".join(l for l in fixture("claude-working").splitlines() if not l.startswith("\u276f") and not l.startswith("\u2500"))
screen(7001, 1, busy)
t = jn(a.wait(lambda l: l.startswith("n term ") and '"0xa1:1"' in l and '"in"' not in l))
if (t.get("model"), t.get("ctx")) != ("Opus 5.5", 80): fail("model and context while working: %r" % {k: t.get(k) for k in ("model", "ctx")})
screen(7001, 1, fixture("claude-idle"))
a.wait(lambda l: l.startswith("n term ") and '"0xa1:1"' in l and '"in"' in l)
k0, t0 = len(kcalls("send-key")), len(kcalls("send-text"))
a.send("s model 0xa1:1 Opus 5.5"); a.pump(0.8)
if len(kcalls("send-key")) != k0 or len(kcalls("send-text")) != t0: fail("s model for a model never offered did something")
a.send("s models 0xa1:1 extra"); a.pump(0.5)
if len(kcalls("send-text")) != t0: fail("a malformed s models typed something")
c0 = len(calls())
a.send("s models 0xa1:1"); a.pump(1.5)
typed = [c for c in calls()[c0:] if c.startswith("stdin ")]
if base64.b64encode(b"/model").decode() not in " ".join(typed): fail("s models did not type /model: %r" % typed)
if not any(c.endswith("send-key --match id:1 enter") for c in kcalls("send-key")[k0:]): fail("s models did not press enter")
a.pump(3.5)
a.send("n pin 0xa1:2"); a.wait(lambda l: l.startswith("n term ") and '"0xa1:2"' in l)
a.send("n pin -"); a.pump(0.5); n = len(a.kind("term")); a.pump(1.0)
if len(a.kind("term")) != n: fail("n term kept coming after n pin -")

# 5. s k: only with the same prompt, one key, only to that window
def drain(): time.sleep(0.8)
def keys(): return [c for c in kcalls("send-key")]
askid = ask["id"]
open(sb + "/calls", "w").close()  # the mode keys of 4c are not this section's
p = Pad()
p.send("s k 0xa1:2 1 %s" % askid); drain()
want = "kitty @ --to unix:%s/run/kitty-7001 send-key --match id:2 1" % sb
if keys() != [want]: fail("s k with the live prompt: %r" % keys())
open(sb + "/calls", "w").close()
for line in ["s k 0xa1:2 1 deadbeef",              # another prompt now
             "s k 0xa1:1 1 %s" % askid,            # the window is not at that prompt
             "s k 0xa1:2 9 %s" % askid,            # 9 is not one of its options
             "s k 0xa1:2 1 XYZ",                   # malformed ASKID
             "s k 0xa4:1 enter",                   # a shell
             "s k 0xdead:99 1", "s k 0xa9:1 1",    # gone
             "s k 0xa1:2 ctrl+c", "s k 0xa1:2 super+q", "s k 0xa1:2 f5", "s k 0xa1:2 1+1",
             "s k bad 1", "s k 0xa1 1", "s k 0xa1:2", "s k"]:
    p.send(line)
drain()
if keys(): fail("refused lines sent keys: %r" % keys())
# no ASKID: the key goes straight to the named window (Esc is kitty's "escape")
p.send("s k 0xa1:1 esc"); p.send("s k 0xa3:1 shift+tab"); drain()
if keys() != ["kitty @ --to unix:%s/run/kitty-7001 send-key --match id:1 escape" % sb,
              "kitty @ --to unix:%s/run/kitty-7003 send-key --match id:1 shift+tab" % sb]: fail("keys without ASKID: %r" % keys())
# the prompt was answered meanwhile: the old ASKID must no longer press anything
open(sb + "/calls", "w").close()
screen(7001, 2, fixture("claude-idle")); time.sleep(0.3)
p.send("s k 0xa1:2 1 %s" % askid); drain()
if keys(): fail("a stale prompt was answered: %r" % keys())
screen(7001, 2, fixture("claude-bash-permission"))
# the agent exited: the window is now a shell
ls(7001, win(1, CLAUDE), win(2, ["/bin/bash"])); open(sb + "/calls", "w").close()
p.send("s k 0xa1:2 enter"); p.send("s t 0xa1:2 hi"); drain()
if keys() or kcalls("send-text"): fail("sent to a window that no longer runs an agent")
ls(7001, win(1, CLAUDE), win(2, CLAUDE))

# 6. s t: bytes on stdin, never in argv, C0 stripped, at most 4000 bytes
open(sb + "/calls", "w").close()
evil = "$(touch x); rm -rf y `id`"
p.send("s t 0xa1:1 " + evil); p.send("s t 0xa1:1 a\x01b\x1bc\x7fd"); p.send("s t 0xa1:1 ñ ok"); drain()
c = calls()
sent = [base64.b64decode(l.split(" ", 1)[1]).decode() for l in c if l.startswith("stdin ")]
if sent != [evil, "abcd", "ñ ok"]: fail("stdin payloads: %r" % sent)
argv = [l for l in c if l.startswith("kitty ")]
texts = [l for l in argv if " send-text " in l]
if len(texts) != 3 or any(not l.endswith(" send-text --match id:1 --stdin") for l in texts): fail("send-text argv: %r" % texts)
if any("touch" in l or "ñ" in l or "rm -rf" in l for l in argv): fail("the text reached an argv: %r" % argv)
open(sb + "/calls", "w").close()
p.send("s t 0xa1:1 " + "x" * 4001); p.send("s t 0xa1:1 "); p.send("s t 0xa1:1 \x01\x02"); p.send("s t 0xa1:1 " + "y" * 4000); drain()
sent = [base64.b64decode(l.split(" ", 1)[1]) for l in calls() if l.startswith("stdin ")]
if sent != [b"y" * 4000]: fail("long/empty text: %r" % [len(x) for x in sent])
p.send("p"); p.pump(0.5)
if "pong" not in p.lines: fail("a refused s line closed the connection")

# 6a. s e W N TEXT: N backspaces then the text, one stdin write; anything malformed is dropped
open(sb + "/calls", "w").close()
p.send("s e 0xa1:1 3 ab"); p.send("s e 0xa1:1 0  x "); p.send("s e 0xa1:1 2 ")
p.send("s e 0xa1:1 -1 a"); p.send("s e 0xa1:1 x a"); p.send("s e 0xa1:1 0 "); p.send("s e 0xa1:1 0 a\x1bb"); p.send("s e 0xa1:1 99999 a"); drain()
sent = [base64.b64decode(l.split(" ", 1)[1]) for l in calls() if l.startswith("stdin ")]
if sent != [b"\x7f\x7f\x7fab", b" x ", b"\x7f\x7f"]: fail("s e payloads: %r" % sent)
if any(" send-text " in l and not l.endswith(" send-text --match id:1 --stdin") for l in calls() if l.startswith("kitty ")): fail("s e argv: %r" % calls())
p.send("p"); p.pump(0.5)
if p.lines.count("pong") < 2: fail("a refused s e closed the connection")

# 6b. s v W N + WAV: transcribed on the PC and typed into W only; W is "listen" meanwhile (60 s at most)
wav = b"RIFF" + (36).to_bytes(4, "little") + b"WAVEfmt " + b"\0" * 28
def voice(w, data=wav, n=None):
    p.f.write(("s v %s %d\n" % (w, len(data) if n is None else n)).encode() + data)
open(sb + "/calls", "w").close()
n0 = len(a.lines)
voice("0xa1:1"); p.send("p")
p.pump(0.4)
if "pong" not in p.lines: fail("the line after the audio did not parse (stream desync): %r" % p.lines)
live = [x for x in jn(a.wait_after(n0, lambda l: l.startswith("n sess ") and '"state":"listen"' in l))["s"] if x["state"] == "listen"]
if [x["w"] for x in live] != ["0xa1:1"]: fail("listen on the wrong window: %r" % live)
time.sleep(1.0)
sent = [base64.b64decode(l.split(" ", 1)[1]).decode() for l in calls() if l.startswith("stdin ")]
if sent != ["hola desde la voz"]: fail("dictation delivered as %r" % sent)
texts = [l for l in calls() if l.startswith("kitty ") and " send-text " in l]
if len(texts) != 1 or not texts[0].endswith("run/kitty-7001 send-text --match id:1 --stdin"): fail("dictation went elsewhere: %r" % texts)
if len([l for l in calls() if l.startswith("stt ")]) != 1: fail("stt calls: %r" % [l for l in calls() if l.startswith("stt ")])
a.wait_after(n0, lambda l: l.startswith("n sess ") and '"state":"listen"' not in l and l == a.kind("sess")[-1], 3)
# a window that is gone, a bad key, a non-WAV: the bytes are still consumed, nothing is transcribed or typed
open(sb + "/calls", "w").close()
pongs = p.lines.count("pong")
voice("0xdead:9"); voice("0xa4:1"); voice("0xa1:1", b"JUNK" * 20); p.send("p"); p.pump(0.8)
if p.lines.count("pong") != pongs + 1: fail("a refused s v desynced the stream: %r" % p.lines)
if [l for l in calls() if l.startswith(("stt ", "stdin "))]: fail("a refused s v was transcribed or typed: %r" % calls())
# the cap: a slow transcription stops being "listen" after VIVAC_PAD_LISTEN_MAX, the text still arrives
open(sb + "/fk/stt-sleep", "w").write("3")
n1 = len(a.lines); voice("0xa3:1")
a.wait_after(n1, lambda l: l.startswith("n sess ") and '"state":"listen"' in l)
a.wait_after(n1, lambda l: l.startswith("n sess ") and '"state":"listen"' not in l and l == a.kind("sess")[-1], 3)
if any(l.startswith("stdin ") for l in calls()): fail("the text arrived before the slow transcription ended")
time.sleep(2.2)
if not any(l.startswith("stdin ") for l in calls()): fail("the slow dictation never arrived")
os.unlink(sb + "/fk/stt-sleep")
pongs = p.lines.count("pong")
p.send("s v 0xa1:1 0"); p.send("p"); p.pump(0.5)
if p.lines.count("pong") != pongs: fail("a bad s v length must end the stream, not be skipped")
p = Pad(); p.send("s v 0xa1:1 99999999999"); p.send("p"); p.pump(0.5)
if "pong" in p.lines: fail("an s v over the cap must end the stream")
p = Pad()

# 6c. n dirs / s new: the folder list only when asked, frozen per client; one closed launch argv
cfg = home + "/.config/vivac/pc-dirs"
def launches(): return [c for c in calls() if c.startswith("kitty --detach")]
put(cfg, "~/proj\n~/missing\n/etc\n~/escape\n~/extra\n~/proj/../proj\n\n")
open(sb + "/calls", "w").close()
a.send("s new codex 0"); p.send("s new codex 0"); time.sleep(0.6)
if launches(): fail("launched without a prior n dirs request: %r" % launches())
if a.kind("dirs"): fail("an unsolicited n dirs")
a.send("n dirs")
d = jn(a.wait(lambda l: l.startswith("n dirs ")))["d"]
if d != [{"i": 0, "label": "~/other"}, {"i": 1, "label": "~/proj"}, {"i": 2, "label": "~/extra"}]: fail("dirs: %r" % d)
# the list changes after the request: s new still resolves against what the phone saw (S16b)
put(cfg, "~/zzz\n")
for line in ["s new bash 0", "s new claude 99", "s new claude ../x", "s new claude -1", "s new claude 01", "s new claude 0 extra",
             "s new claude", "s new codex 0;touch x", "s new Codex 0", "s new  codex 0", "s new codex 3"]:
    a.send(line)
p.send("s new codex 0")  # another client that never asked
time.sleep(0.6)
if launches(): fail("a refused s new launched: %r" % launches())
a.send("s new codex 0"); a.send("s new claude 1"); time.sleep(0.6)  # the second is inside the rate window
if launches() != ["kitty --detach --directory %s/other %s/bin/codex" % (home, sb)]: fail("launch argv: %r" % launches())
time.sleep(1.2)
a.send("s new claude 2"); time.sleep(0.6)
if launches()[1:] != ["kitty --detach --directory %s/extra %s/bin/claude --allow-dangerously-skip-permissions" % (home, sb)]: fail("second launch: %r" % launches())
if os.path.exists(sb + "/x") or os.path.exists("x"): fail("a shell ran the argument")
n2 = len(a.lines)
a.send("n dirs")
d = jn(a.wait_after(n2, lambda l: l.startswith("n dirs ")))["d"]
if d != [{"i": 0, "label": "~/other"}, {"i": 1, "label": "~/proj"}, {"i": 2, "label": "~/zzz"}]: fail("dirs after the change: %r" % d)
if len(a.kind("dirs")) != 2: fail("one n dirs per request: %d" % len(a.kind("dirs")))
put(cfg, "")

# 7. n off: no more reads; the same for a pad that never said n on
a.send("n off"); a.pump(0.6); open(sb + "/calls", "w").close()
a.pump(1.2)
if [c for c in calls() if " get-text " in c or " ls" in c]: fail("kitty polled after n off: %r" % calls()[:3])
a.send("n pin 0xa1:2"); a.pump(0.8)
if len(a.kind("term")) != n: fail("n term after n off")

# 8. the link off: every s verb is refused
subprocess.run([tool, "link", "off"], check=True, stdout=subprocess.DEVNULL)
time.sleep(0.5); open(sb + "/calls", "w").close()
q = Pad()
q.send("s k 0xa1:1 esc"); q.send("s t 0xa1:1 hi"); q.send("n pin 0xa1:1"); q.send("n dirs"); q.send("s new codex 0"); q.pump(0.8)
if calls(): fail("a verb ran with the link off: %r" % calls())
subprocess.run([tool, "link", "on"], check=True, stdout=subprocess.DEVNULL)

# 9. att: "ask" at a prompt, "done" for an unseen reply, omitted otherwise; a change of att alone sends one line
import datetime
def entry(kind, text="MARKER-secret", into=None):
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"
    open(into or log, "a").write(json.dumps({"type": kind, "uuid": "bbbb0001-0", "timestamp": now,
                                     "message": {"role": kind, "content": [{"type": "text", "text": text}]}}) + "\n")
def recs(l): return {x["w"]: x for x in jn(l)["s"]}
def latest(c): return recs(c.kind("sess")[-1])
def att(c, w, want, secs=4):
    """Waits until the last n sess says want (None: no att) for w."""
    c.wait(lambda l: c.kind("sess") and latest(c).get(w, {}).get("att", None) == want and w in latest(c), secs)
    return latest(c)[w]
statefile = sb + "/state/vivac/pc-pad/attention.json"
open(sb + "/calls", "w").close()
ls(7001, win(1, CLAUDE), win(2, CLAUDE)); clients(("0xa1", 11, "kitty", 7001))
screen(7001, 1, fixture("claude-idle")); screen(7001, 2, fixture("claude-bash-permission"))
put(sb + "/hypr/active.json", "{}")
c = Pad(); c.send("n on")
att(c, "0xa1:2", "ask")
if "att" in latest(c)["0xa1:1"]: fail("att without anything to tell: %r" % latest(c)["0xa1:1"])
plain = latest(c)["0xa1:1"]
entry("assistant")
lit = att(c, "0xa1:1", "done")
if {k: v for k, v in lit.items() if k != "att"} != plain: fail("att changed other fields: %r != %r" % (lit, plain))
n0 = len(c.kind("sess")); c.pump(1.5)
if len(c.kind("sess")) != n0: fail("an unchanged att was sent again")
entry("user")
att(c, "0xa1:1", None); c.pump(1.2)
if len(c.kind("sess")) != n0 + 1: fail("clearing att sent %d lines" % (len(c.kind("sess")) - n0))
if latest(c)["0xa1:1"] != plain: fail("without att the record is as before: %r" % latest(c)["0xa1:1"])
# a dictation makes the window "listen" and it still asks
open(sb + "/fk/stt-sleep", "w").write("1.5")
c.f.write(("s v 0xa1:2 %d\n" % len(wav)).encode() + wav)
c.wait(lambda l: c.kind("sess") and latest(c)["0xa1:2"]["state"] == "listen")
if latest(c)["0xa1:2"].get("att") != "ask": fail("listen lost att: %r" % latest(c)["0xa1:2"])
c.wait(lambda l: c.kind("sess") and latest(c)["0xa1:2"]["state"] == "needs", 5)
os.unlink(sb + "/fk/stt-sleep"); time.sleep(0.3)
# the state file: private, ids and times only
if os.stat(statefile).st_mode & 0o777 != 0o600: fail("state mode %o" % (os.stat(statefile).st_mode & 0o777))
if "MARKER" in open(statefile).read(): fail("transcript text in the state file")
# without a subscriber nothing is read or written
c.send("n off"); c.pump(0.8); open(sb + "/calls", "w").close()
before = open(statefile, "rb").read()
entry("assistant"); c.pump(1.5)
if [x for x in calls() if " get-text " in x or " ls" in x]: fail("read without a subscriber: %r" % calls()[:3])
if open(statefile, "rb").read() != before: fail("state written without a subscriber")
# finished while closed, across a restart of the bridge: still unseen
os.kill(int(sys.argv[7]), 0)
os.kill(int(sys.argv[7]), 15)
time.sleep(0.5)
again = subprocess.Popen([tool, "serve"], stderr=open(sb + "/serve.log", "a"))
import atexit
atexit.register(again.kill)
for _ in range(50):
    try: socket.create_connection(("127.0.0.1", port), 0.2).close(); break
    except OSError: time.sleep(0.1)
c = Pad(); c.send("n on")
att(c, "0xa1:1", "done")

# 10. what clears "done": a pin, a valid s verb, the PC's focus. Nothing clears "ask"
def lit(w="0xa1:1", into=None):
    time.sleep(0.1); entry("assistant", into=into or log); att(c, w, "done")
def quiet(w="0xa1:1", secs=1.5):
    """No n sess from now on says done for w."""
    n = len(c.lines); c.pump(secs)
    if any(recs(l).get(w, {}).get("att") == "done" for l in c.lines[n:] if l.startswith("n sess ")): fail("%s lit done" % w)
# a malformed or forbidden verb has no target: it clears nothing
for bad in ("s k 0xa1:1 ctrl+c", "s k bad enter", "s k 0xa1:1 enter XYZ", "n pin 0xa1:99"):
    c.send(bad)
c.pump(1.5)
if latest(c)["0xa1:1"].get("att") != "done": fail("a refused verb cleared done: %r" % latest(c)["0xa1:1"])
# a valid verb whose window resolves clears, even when the key is then refused (the prompt is gone)
open(sb + "/calls", "w").close()
c.send("s k 0xa1:1 1 deadbeef"); att(c, "0xa1:1", None)
if kcalls("send-key"): fail("a stale ask id pressed a key: %r" % kcalls("send-key"))
for verb in ("s t 0xa1:1 hi", "s k 0xa1:1 esc"):
    lit(); c.send(verb); att(c, "0xa1:1", None)
lit(); c.f.write(("s v 0xa1:1 %d\n" % len(wav)).encode() + wav); att(c, "0xa1:1", None)
time.sleep(1.2)
# the pin: clears, and a turn that finishes while it is watched never lights, not even after unpinning
lit(); c.send("n pin 0xa1:1"); att(c, "0xa1:1", None)
time.sleep(0.1); entry("assistant"); quiet()
c.send("n pin -"); quiet()
# two sessions on one desktop: opening one leaves the other lit
sid2 = "22222222-2222-2222-2222-222222222222"
json.dump({"pid": 202, "sessionId": sid2, "cwd": home + "/proj"}, open(home + "/.claude/sessions/202.json", "w"))
log2 = home + "/.claude/projects/p/%s.jsonl" % sid2
open(log2, "w").close()
screen(7001, 2, fixture("claude-idle"))
lit("0xa1:2", log2); lit("0xa1:1")
c.send("n pin 0xa1:1"); att(c, "0xa1:1", None); c.send("n pin -")
if latest(c)["0xa1:2"].get("att") != "done": fail("the sibling lost done: %r" % latest(c)["0xa1:2"])
# PC focus: the kitty of the active window, and only the tab it shows
def front(first):
    put("%s/fk/kitty-7001.ls" % sb, json.dumps([{"id": 1, "is_focused": True, "tabs": [
        {"id": 1, "is_active": first, "windows": [dict(win(1, CLAUDE), is_active=True)]},
        {"id": 2, "is_active": not first, "windows": [dict(win(2, CLAUDE), is_active=True)]}]}]))
front(True); lit("0xa1:1")
put(sb + "/hypr/active.json", json.dumps({"pid": 7001, "address": "0xa1"}))
att(c, "0xa1:1", None, 9)
if latest(c)["0xa1:2"].get("att") != "done": fail("focus cleared the other tab: %r" % latest(c)["0xa1:2"])
time.sleep(0.1); entry("assistant"); quiet("0xa1:1")
# nothing clears ask: not the pin, not a verb, not the focus
screen(7001, 2, fixture("claude-bash-permission")); att(c, "0xa1:2", "ask")
front(False)
c.send("n pin 0xa1:2"); c.send("s t 0xa1:2 hi"); c.send("s k 0xa1:2 1 deadbeef")
c.pump(6.0)
if latest(c)["0xa1:2"].get("att") != "ask": fail("looking cleared ask: %r" % latest(c)["0xa1:2"])
c.send("n pin -"); put(sb + "/hypr/active.json", "{}")

# 11. an Attention that fails is logged and the records go out without att
import contextlib, io
loader = importlib.machinery.SourceFileLoader("pad", tool)
pad = importlib.util.module_from_spec(importlib.util.spec_from_loader("pad", loader)); loader.exec_module(pad)
class Broken:
    def apply(self, *a): raise RuntimeError("boom")
class FakeScanner:
    meta = {}
    def scan(self, clients): return [{"w": "0xa1:1", "state": "turn"}]
class FakeClient:
    sess_sent, pin, got = None, None, []
    def feed_put(self, lines): self.got += lines; return True
pad.hypr_json = lambda *a: []
pad.link_is_off = lambda: False
pad.FEED.attention, pad.FEED.scanner, pad.FEED.subs = Broken(), FakeScanner(), [FakeClient()]
err = io.StringIO()
with contextlib.redirect_stderr(err):
    pad.FEED.sess_tick()
sent = [x.decode() if isinstance(x, bytes) else x for x in FakeClient.got]
if len(sent) != 1 or '"att"' in sent[0] or "0xa1:1" not in sent[0]: fail("sessions were lost with Attention broken: %r" % sent)
if "boom" not in err.getvalue(): fail("the failure was not logged: %r" % err.getvalue())
print("sessions ok")
PY
echo "ok: pc sessions"
