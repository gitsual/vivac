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
	# the whole scrollback with its colours (--extent all --ansi) is another file, when there is one
	if [[ "$all" == *"--extent all"* && -f "$FK/$name.$id.all" ]]; then
		cat "$FK/$name.$id.all"
		exit 0
	fi
	[[ -f "$FK/$name.$id.txt" ]] || exit 1
	cat "$FK/$name.$id.txt"
	;;
get-colors)
	[[ -f "$FK/$name.colors" ]] || exit 1
	cat "$FK/$name.colors"
	;;
send-text) printf 'stdin %s\n' "$(base64 -w0)" >>"$CALLS" ;;
send-key)
	# a key may change what the window shows: "$FK/NAME.ID.after-KEY", when there is one, becomes its screen
	all="$*"
	id="${all##*--match id:}"
	key="${id#* }"
	id="${id%% *}"
	[[ -f "$FK/$name.$id.after-$key" ]] && cp "$FK/$name.$id.after-$key" "$FK/$name.$id.txt"
	;;
close-window) ;;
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
printf '#!/usr/bin/env bash\nprintf "chromium %%s\\n" "$*" >>"$CALLS"\n' >"$sandbox/bin/chromium"
chmod +x "$sandbox/bin"/*
mkdir -p "$sandbox/userhome/other" "$sandbox/userhome/extra" "$sandbox/userhome/zzz" "$sandbox/userhome/.config/vivac"
ln -s /usr "$sandbox/userhome/escape"
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export HYPR_STATE="$sandbox/hypr" FK="$sandbox/fk" CALLS="$sandbox/calls" HOME="$sandbox/userhome"
export HYPRCTL="$sandbox/bin/hyprctl-fake" VIVAC_KITTY="$sandbox/bin/kitty-fake" ADB="$sandbox/bin/adb"
export XDG_RUNTIME_DIR="$sandbox/run" XDG_STATE_HOME="$sandbox/state" HYPRLAND_INSTANCE_SIGNATURE=fakesig
export VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1 VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=30
export PATH="$sandbox/bin:$PATH" VIVAC_PAD_LAUNCH_EVERY=1.5
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >>"%s/pcw.log"\n' "$sandbox" >"$sandbox/bin/pcw-fake"; chmod +x "$sandbox/bin/pcw-fake"
export VIVAC_PC_WINDOWS="$sandbox/bin/pcw-fake" VIVAC_PAD_NEW_WAIT=1.2
unset WAYLAND_DISPLAY
export VIVAC_PAD_STT="$sandbox/bin/stt" VIVAC_PAD_LISTEN_MAX=1.5
export VIVAC_VIEW_PROC="$sandbox/proc" VIVAC_PAD_SESS_EVERY=0.4 VIVAC_PAD_SESS_FAST=0.15 VIVAC_PAD_TEXT_EVERY=0.3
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
webat = caps.pop("webat", None)
caps.pop("tele", None)  # the TV mode's own capability has its own test
caps.pop("games", None)  # and so do the games it publishes
if not (isinstance(webat, str) and re.fullmatch(r"127\.0\.0\.1:\d{2,5}", webat)): fail("caps webat: %r" % webat)
if caps != {"v": 1, "sess": 1, "send": 1, "dirs": 1, "edit": 1, "launch": ["claude", "codex"], "term": 1, "tty": 1, "snaps": 1, "hist": 1, "mode": 1, "model": 1, "queue": 1, "move": 1, "media": 1, "close": 1, "files": 1, "agents": 1, "agstop": 1, "rest": 1, "webnew": 1, "newws": 1, "view": 1}: fail("caps: %r" % caps)
if not isinstance(power, list) or not set(power) <= {"off", "reboot", "suspend"}: fail("caps power: %r" % power)
sess = jn(a.kind("sess")[0])["s"]
by = {x["w"]: x for x in sess}
# a kitty window that runs no agent is a terminal: a session too, at rest while its shell waits
if sorted(by) != ["0xa1:1", "0xa1:2", "0xa3:1", "0xa4:1"]: fail("sessions (non-kitty must be absent): %r" % sorted(by))
t4 = by["0xa4:1"]
if (t4["agent"], t4["state"], t4["ws"], t4["dir"], t4["last"]) != ("term", "", 1, "~/proj", "$"): fail("a terminal's session: %r" % t4)
if by["0xa1:1"]["state"] != "turn" or by["0xa1:2"]["state"] != "needs" or by["0xa3:1"]["state"] != "working": fail("states: %r" % {k: v["state"] for k, v in by.items()})
if (by["0xa3:1"]["ws"], by["0xa3:1"]["a"], by["0xa3:1"]["agent"]) != (3, "0xa3", "claude"): fail("a session outside the phone's set: %r" % by["0xa3:1"])
if by["0xa3:1"]["dir"] != "~/other" or by["0xa1:1"]["dir"] != "~/proj": fail("dir labels: %r %r" % (by["0xa1:1"]["dir"], by["0xa3:1"]["dir"]))
ask = by["0xa1:2"]["ask"]
if [o["k"] for o in ask["opts"]] != ["1", "2", "3"] or "ask" in by["0xa1:1"]: fail("ask: %r" % ask)
if len(a.kind("sess")[0].encode()) > 16 * 1024: fail("n sess over 16 KB")

# 2b. n rest (caps.rest): the ten desktops that are not the phone's with their windows, after the sessions
first_rest = a.wait(lambda l: l.startswith("n rest "))
if a.lines.index(first_rest) < a.lines.index(a.kind("sess")[0]): fail("n rest came before n sess")
rest = jn(first_rest)
if list(rest) != ["ws"] or [w["id"] for w in rest["ws"]] != list(range(1, 11)): fail("n rest desktops: %r" % rest)
there = {w["id"]: w["windows"] for w in rest["ws"] if w["windows"]}
if there != {1: [{"a": "0xa4", "c": "kitty", "t": "x"}], 3: [{"a": "0xa3", "c": "kitty", "t": "x"}]}: fail("n rest windows: %r" % there)

# 3. a second identical tick sends nothing; a change sends one line
a.pump(1.5)
if len(a.kind("sess")) != 1: fail("an unchanged tick sent %d sess lines" % len(a.kind("sess")))
if len(a.kind("rest")) != 1: fail("an unchanged tick sent %d rest lines" % len(a.kind("rest")))
# a window showing up on one of the other ten is one new n rest; a special workspace is nobody's
was_clients = open(sb + "/hypr/clients.json").read()
put(sb + "/hypr/clients.json", json.dumps(json.loads(was_clients) + [
    {"address": "0xc9", "mapped": True, "workspace": {"id": 7, "name": "7"}, "class": "mpv", "title": "film", "pid": 7900},
    {"address": "0xca", "mapped": True, "workspace": {"id": -98, "name": "special:magic"}, "class": "mpv", "title": "aside", "pid": 7901}]))
r = jn(a.wait(lambda l: l.startswith("n rest ") and "0xc9" in l))
if [w["windows"] for w in r["ws"] if w["id"] == 7] != [[{"a": "0xc9", "c": "mpv", "t": "film"}]] or "0xca" in json.dumps(r): fail("n rest after a new window: %r" % r)
# while the sets are swapped the other ten are 11-20
put(sb + "/run/vivac-phone-screen.swapped", "")
r = jn(a.wait(lambda l: l.startswith("n rest ") and '"id":11' in l))
if [w["id"] for w in r["ws"]] != list(range(11, 21)) or {w["id"] for w in r["ws"] if w["windows"]} != {11, 12}: fail("n rest while swapped: %r" % r)
os.remove(sb + "/run/vivac-phone-screen.swapped")
n0 = len(a.lines)
put(sb + "/hypr/clients.json", was_clients)
if a.wait_after(n0, lambda l: l.startswith("n rest ") and "0xc9" not in l and '"id":1,' in l) != first_rest: fail("n rest did not come back to what it was")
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
# an installed phone against the raised caps: a long reply leaves whole, in a line it still accepts (131072, cut at 4000)
long_reply = '"\\\n\U0001f600 ' * 1600  # 9600 units
n0 = len(a.lines)
say("aaaa0004", "assistant", long_reply + "\ud800")
raw = a.wait_after(n0, lambda l: l.startswith("n hist "))
h = jn(raw)
if len(raw[len("n hist "):].encode("utf-16-le")) // 2 > 131072: fail("an installed phone rejects the frame")
if [(e["id"], e["r"]) for e in h["add"]] != [("aaaa0004", "a")] or not h["add"][0]["t"][:4000].strip(): fail("old phone entry: %r" % h["add"][0]["id"])
if h["add"][0]["t"] != long_reply + "\ufffd": fail("the long reply was not sent whole: %d" % len(h["add"][0]["t"]))
# 4b'. n queue: the prompts waiting in Claude's queue, whole each time it changes, and never when it did not
if a.kind("queue"): fail("an empty queue was announced: %r" % a.kind("queue"))
def qop(op, content=None):
    open(log, "a").write(json.dumps(dict({"type": "queue-operation", "operation": op}, **({} if content is None else {"content": content}))) + "\n")
n0 = len(a.lines)
qop("enqueue", "luego esto"); qop("enqueue", "y esto")
q = jn(a.wait_after(n0, lambda l: l.startswith("n queue ")))
if q != {"w": "0xa1:1", "q": ["luego esto", "y esto"]}: fail("n queue: %r" % q)
if len(a.kind("hist")) != 3: fail("a queue change resent the conversation: %d" % len(a.kind("hist")))
n0 = len(a.lines)
qop("popAll", "luego esto\ny esto")
q = jn(a.wait_after(n0, lambda l: l.startswith("n queue ")))
if q != {"w": "0xa1:1", "q": []}: fail("n queue emptied: %r" % q)
a.pump(1.0)
if len(a.kind("queue")) != 2: fail("an unchanged queue was sent again: %d" % len(a.kind("queue")))
# 4b''. n ags: the agents that session launched, when there are some; n ag ID shows that agent's conversation
if a.kind("ags"): fail("agents were announced with none launched: %r" % a.kind("ags"))
subs = log[:-len(".jsonl")] + "/subagents"; os.makedirs(subs)
def sub_say(aid, uid, role, text):
    c = text if role == "user" else [{"type": "text", "text": text}]
    open("%s/agent-%s.jsonl" % (subs, aid), "a").write(json.dumps({"type": role, "uuid": uid + "-0", "isSidechain": True, "agentId": aid, "message": {"role": role, "content": c}}) + "\n")
n0 = len(a.lines)
sub_say("apart-a-01", "bbbb0001", "user", "haz la parte A"); sub_say("apart-a-01", "bbbb0002", "assistant", "hecha")
json.dump({"name": "part-a", "description": "La parte A"}, open(subs + "/agent-apart-a-01.meta.json", "w"))
qop("enqueue", "despierta")  # the session's transcript moves: the folder of agents is looked at again
g = jn(a.wait_after(n0, lambda l: l.startswith("n ags ")))
if g != {"w": "0xa1:1", "a": [{"i": "apart-a-01", "name": "part-a", "desc": "La parte A"}]}: fail("n ags: %r" % g)
hists = len(a.kind("hist"))
a.send("n ag nope"); a.send("n ag ../x"); a.pump(0.8)
if len(a.kind("hist")) != hists: fail("an agent that is not there changed the conversation")
n0 = len(a.lines); a.send("n ag apart-a-01")
h = jn(a.wait_after(n0, lambda l: l.startswith("n hist ")))
if h != {"w": "0xa1:1", "ag": "apart-a-01", "all": [{"id": "bbbb0001", "r": "u", "t": "haz la parte A"}, {"id": "bbbb0002", "r": "a", "t": "hecha"}]}: fail("the agent's conversation: %r" % h)
n0 = len(a.lines); sub_say("apart-a-01", "bbbb0003", "assistant", "y probada")
h = jn(a.wait_after(n0, lambda l: l.startswith("n hist ")))
if h != {"w": "0xa1:1", "ag": "apart-a-01", "add": [{"id": "bbbb0003", "r": "a", "t": "y probada"}]}: fail("the agent's conversation grows: %r" % h)
n0 = len(a.lines); a.send("n ag -")
h = jn(a.wait_after(n0, lambda l: l.startswith("n hist ")))
if "ag" in h or [e["id"] for e in h.get("all", [])][:2] != ["aaaa0001", "aaaa0002"]: fail("back to the session's own conversation: %r" % {k: h[k] for k in h if k != "all"})
qop("popAll", "despierta"); a.pump(0.8)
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
# 4c'. s mv: an agent's window goes to any of the twenty desktops; a window with no agent, or a bad desktop, goes nowhere
def moves(): return open(sb + "/pcw.log").read().splitlines() if os.path.exists(sb + "/pcw.log") else []
a.send("s mv 0xa1:1 0"); a.send("s mv 0xa1:1 21"); a.send("s mv 0xa1:1 x"); a.send("s mv 0xdead:1 3"); a.send("s mv 0xa1:1 3 4"); a.pump(0.8)
if moves(): fail("a bad s mv moved a window: %r" % moves())
a.send("s mv 0xa1:1 3"); a.pump(1.0)
if moves() != ["send 0xa1 3"]: fail("s mv: %r" % moves())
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
# a terminal takes keys and text from a phone that was told it is one (a, not p), Ctrl+C among them
a.send("s k 0xa4:1 enter"); a.send("s k 0xa4:1 ctrl+c"); a.send("s k 0xa4:1 ctrl+q"); a.send("s k 0xa1:1 ctrl+c"); a.send("s t 0xa4:1 ls -la"); drain()
if keys() != ["kitty @ --to unix:%s/run/kitty-7004 send-key --match id:1 enter" % sb,
              "kitty @ --to unix:%s/run/kitty-7004 send-key --match id:1 ctrl+c" % sb]: fail("keys to a terminal: %r" % keys())
if [base64.b64decode(l.split(" ", 1)[1]).decode() for l in calls() if l.startswith("stdin ")] != ["ls -la"]: fail("text to a terminal: %r" % calls())
# what only an agent takes, a terminal does not: a pasted file would be run by Enter
open(sb + "/calls", "w").close()
a.send("s models 0xa4:1"); a.send("s m 0xa4:1 plan"); drain()
if keys() or kcalls("send-text"): fail("an agent's verb reached a terminal: %r" % calls())
# a command runs in it: working, until the shell waits again
ls(7004, win(1, ["sleep", "9"]))
a.wait(lambda l: l.startswith("n sess ") and {x["w"]: x["state"] for x in jn(l)["s"]}.get("0xa4:1") == "working", 8)  # the window list is read every 5 s
ls(7004, win(1, ["-bash"]))
a.wait(lambda l: l == a.kind("sess")[-1] and {x["w"]: x["state"] for x in jn(l)["s"]}.get("0xa4:1") == "", 8)
# the agent exited: the window is now a shell, and what was meant for the agent is not typed into it
ls(7001, win(1, CLAUDE), win(2, ["/bin/bash"])); open(sb + "/calls", "w").close()
p.send("s k 0xa1:2 enter"); p.send("s t 0xa1:2 hi"); drain()
if keys() or kcalls("send-text"): fail("sent to a window that no longer runs an agent")
a.send("s k 0xa1:2 enter"); a.send("s t 0xa1:2 hi"); drain()
if keys() or kcalls("send-text"): fail("the phone was told of an agent there, and its line went to the shell: %r" % calls())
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
if launches() != ["kitty --detach --directory %s/other %s/bin/codex --dangerously-bypass-approvals-and-sandbox" % (home, sb)]: fail("launch argv: %r" % launches())
time.sleep(1.2)
a.send("s new claude 2"); time.sleep(0.6)
if launches()[1:] != ["kitty --detach --directory %s/extra %s/bin/claude --dangerously-skip-permissions" % (home, sb)]: fail("second launch: %r" % launches())
if os.path.exists(sb + "/x") or os.path.exists("x"): fail("a shell ran the argument")
# s new web (caps.webnew): a new window of the computer's browser, the same closed way and at the same pace
def browsers(): return [c for c in calls() if c.startswith("chromium")]
time.sleep(1.6)
for line in ["s new web 0", "s new Web", "s new web;touch x", "s new  web"]:
    a.send(line)
time.sleep(0.5)
if browsers(): fail("a refused s new web launched: %r" % browsers())
a.send("s new web"); a.send("s new web"); time.sleep(0.6)
if browsers() != ["chromium --new-window"]: fail("browser launch: %r" % browsers())
time.sleep(1.6)
# a launch says how it went (n new), and with a desktop named (caps.newws) the window that shows up is sent there
def pcw(): return open(sb + "/pcw.log").read().split("\n")[:-1] if os.path.exists(sb + "/pcw.log") else []
def news(since): a.pump(0.2); return [jn(l) for l in a.lines[since:] if l.startswith("n new ")]
a.pump(0.3)  # the launches above have answered by now
was, moved, n3 = json.load(open(sb + "/hypr/clients.json")), len(pcw()), len(a.lines)
for line in ["s new web 0", "s new web 21", "s new web 07", "s new claude 0 21", "s new web 7 x"]:
    a.send(line)
time.sleep(0.5)
if len(browsers()) != 1 or news(n3): fail("a launch to no desktop ran: %r %r" % (browsers(), news(n3)))
a.send("s new web 7"); time.sleep(0.5)
put(sb + "/hypr/clients.json", json.dumps(was + [{"address": "0xb7", "mapped": True, "workspace": {"id": 4, "name": "4"}, "class": "Chromium", "title": "x", "pid": 7100}]))
time.sleep(1.0)
if news(n3) != [{"agent": "web", "ok": 1, "ws": 7}]: fail("n new: %r" % news(n3))
if pcw()[moved:] != ["send 0xb7 7"]: fail("the new window was not sent to its desktop: %r" % pcw()[moved:])
put(sb + "/hypr/clients.json", json.dumps(was))
time.sleep(1.0)
a.pump(0.2); n3 = len(a.lines)
a.send("s new web 5"); time.sleep(2.0)  # nothing shows up
if news(n3) != [{"agent": "web", "ok": 0, "ws": 5}]: fail("n new without a window: %r" % news(n3))
if pcw()[moved + 1:]: fail("a window was moved for a launch that showed none")
n2 = len(a.lines)
a.send("n dirs")
d = jn(a.wait_after(n2, lambda l: l.startswith("n dirs ")))["d"]
if d != [{"i": 0, "label": "~/other"}, {"i": 1, "label": "~/proj"}, {"i": 2, "label": "~/zzz"}]: fail("dirs after the change: %r" % d)
if len(a.kind("dirs")) != 2: fail("one n dirs per request: %d" % len(a.kind("dirs")))
put(cfg, "")

# 6c2. a pinned terminal also sends n tty: its scrollback and screen with their colours (only colour escapes are
# left), and the colours the terminal has on the computer
E = "\x1b"
put("%s/fk/kitty-7004.1.all" % sb, "old line\n" + E + "[32mgreen" + E + "[0m and " + E + "[1;38;5;208mbold" + E + "[m" + E + "[2K" + E + "]0;title\x07\n\n$ ls\n" + E + "[34mdir" + E + "[0m\n$ \n\n")
put("%s/fk/kitty-7004.colors" % sb, "background #101010\nforeground #eeeeee\n" + "".join("color%d #0000%02x\n" % (i, i) for i in range(16)) + "cursor #ffffff\ncolor200 #123456\n")
a.send("n pin 0xa4:1")
ty = jn(a.wait(lambda l: l.startswith("n tty ") and "old line" in l))
if ty["w"] != "0xa4:1" or ty["l"] != ["old line", E + "[32mgreen" + E + "[0m and " + E + "[1;38;5;208mbold" + E + "[m", "", "$ ls", E + "[34mdir" + E + "[0m", "$"]: fail("n tty lines: %r" % ty)
if ty["pal"] != {"fg": "#eeeeee", "bg": "#101010", "c": ["#0000%02x" % i for i in range(16)]}: fail("n tty palette: %r" % ty.get("pal"))
n_tty = len(a.kind("tty")); a.pump(1.2)
if len(a.kind("tty")) != n_tty: fail("an unchanged terminal sent n tty again")
big = "\n".join("line %d %s" % (i, "x" * 500) for i in range(900))
put("%s/fk/kitty-7004.1.all" % sb, big + "\n")
ty = jn(a.wait(lambda l: l.startswith("n tty ") and "line 899" in l))
if len(ty["l"]) > 300 or any(len(x) > 400 for x in ty["l"]) or not ty["l"][-1].startswith("line 899"): fail("n tty limits: %d lines" % len(ty["l"]))
if len(a.kind("tty")[-1].encode()) > 64 * 1024: fail("n tty over 64 KiB")
a.send("n pin 0xa1:1"); a.pump(0.8); n_tty = len(a.kind("tty")); a.pump(0.8)
if len(a.kind("tty")) != n_tty: fail("an agent's window sent n tty")
a.send("n pin -"); a.pump(0.4)

# 6c3. s c: what Tab would complete, or the shell's earlier command, comes back for the phone's field (n comp), and
# the shell's own line is left empty (Ctrl+U)
open(sb + "/calls", "w").close()
screen(7004, 1, "$ ls\nfile\n$ ")
put("%s/fk/kitty-7004.1.after-tab" % sb, "$ ls\nfile\n$ git status")
a.send("s c 0xa4:1 tab git sta")
c = jn(a.wait(lambda l: l.startswith("n comp ")))
if c != {"w": "0xa4:1", "t": "git status"}: fail("n comp for tab: %r" % c)
if [base64.b64decode(l.split(" ", 1)[1]).decode() for l in calls() if l.startswith("stdin ")] != ["git sta"]: fail("the text to complete was not typed: %r" % calls())
if [x.rsplit(" ", 1)[1] for x in kcalls("send-key")] != ["tab", "ctrl+u"]: fail("keys for tab: %r" % kcalls("send-key"))
os.remove("%s/fk/kitty-7004.1.after-tab" % sb)
open(sb + "/calls", "w").close(); screen(7004, 1, "$ ls\nfile\n$ "); n_c = len(a.kind("comp"))
put("%s/fk/kitty-7004.1.after-up" % sb, "$ ls\nfile\n$ make test")
n0 = len(a.lines); a.send("s c 0xa4:1 up")
c = jn(a.wait_after(n0, lambda l: l.startswith("n comp ")))
if c != {"w": "0xa4:1", "t": "make test"}: fail("n comp for up: %r" % c)
if [x.rsplit(" ", 1)[1] for x in kcalls("send-key")] != ["up", "ctrl+u"]: fail("keys for up: %r" % kcalls("send-key"))
os.remove("%s/fk/kitty-7004.1.after-up" % sb)
# refused: an agent's window, a key that is not one of the three, text with up, no text with tab, a busy terminal
open(sb + "/calls", "w").close(); screen(7004, 1, "$ ls\nfile\n$ "); n_c = len(a.kind("comp"))
for line in ["s c 0xa1:1 tab git", "s c 0xa4:1 enter", "s c 0xa4:1 up x", "s c 0xa4:1 tab", "s c 0xa4:1"]: a.send(line)
ls(7004, win(1, ["sleep", "9"])); time.sleep(0.2); a.send("s c 0xa4:1 tab git"); time.sleep(1.2); ls(7004, win(1, ["-bash"]))
if kcalls("send-key") or kcalls("send-text") or len(a.kind("comp")) != n_c: fail("a refused s c did something: %r" % calls())

# 6d. s new term: a terminal in that folder (kitty with its own shell, nothing else in the argv)
time.sleep(1.6); open(sb + "/calls", "w").close()
a.send("n dirs"); a.pump(0.5)
a.send("s new term 0"); time.sleep(0.6)
if launches() != ["kitty --detach --directory %s/other" % home]: fail("s new term: %r" % launches())

# 6e. s x: a terminal closes like an agent's window; the browser's window (W = ADDR:0) through vivac-pc-windows
open(sb + "/calls", "w").close(); shut0 = len(pcw())
clients(("0xa1", 11, "kitty", 7001), ("0xa3", 3, "kitty", 7003), ("0xa4", 1, "kitty", 7004), ("0xa5", 12, "firefox", 7005), ("0xa6", 14, "chromium", 7006))
a.send("s x 0xa4:1"); a.send("s x 0xa6:0"); a.send("s x 0xa5:0"); a.send("s x 0xa1:0"); a.send("s x 0xdead:0"); time.sleep(0.8)
shut = [c for c in calls() if " close-window " in c]
if len(shut) != 1 or "kitty-7004" not in shut[0] or not shut[0].endswith("--match id:1"): fail("closing a terminal: %r" % shut)
if pcw()[shut0:] != ["close 0xa6"]: fail("closing the browser's window: %r" % pcw()[shut0:])

# 6f. n view (caps.view): what a viewer started from the terminal the phone has open shows, handed to the phone
def task(pid, ppid, cwd, *argv):
    d = "%s/proc/%d" % (sb, pid); os.makedirs(d)
    open(d + "/stat", "w").write("%d (x) S %d 1 1 0\n" % (pid, ppid))
    open(d + "/cmdline", "wb").write(b"".join(x.encode() + b"\0" for x in argv))
    os.symlink(cwd, d + "/cwd")
os.makedirs(home + "/films", exist_ok=True); open(home + "/films/film.mp4", "wb").write(b"0123456789")
task(7004, 1, home, "kitty"); task(7300, 7004, home + "/films", "mpv", "film.mp4"); task(7001, 1, home, "kitty"); task(7301, 7001, home + "/films", "mpv", "film.mp4")
base = [("0xa1", 11, "kitty", 7001), ("0xa3", 3, "kitty", 7003), ("0xa4", 1, "kitty", 7004), ("0xa5", 12, "firefox", 7005)]
clients(*base, ("0xb9", 1, "mpv", 7300), ("0xba", 11, "mpv", 7301))
other = Pad(); other.send("n on"); other.wait(lambda l: l.startswith("n sess "))
a.pump(1.0)
if a.kind("view"): fail("a viewer was told of with no terminal open on the phone: %r" % a.kind("view"))
a.send("n pin 0xa4:1")
v = jn(a.wait(lambda l: l.startswith("n view ") and "film" in l))["v"]
if len(v) != 1 or {k: v[0][k] for k in ("kind", "name", "w")} != {"kind": "video", "name": "film.mp4", "w": "0xa4:1"} or sorted(v[0]) != ["id", "kind", "name", "w"]:
    fail("n view: %r" % v)
vid = v[0]["id"]
if not re.fullmatch(r"[A-Za-z0-9_-]{22,}", vid) or home in json.dumps(v): fail("n view gives the path away or a weak id: %r" % v)
other.pump(0.6)
if other.kind("view"): fail("a phone without that terminal open was told: %r" % other.kind("view"))
# n vt ID: the phone shows it now, so the window here closes; only one of the ids that phone was given
shut0 = len(pcw())
other.send("n vt " + vid); a.send("n vt " + "A" * 22); a.send("n vt x y"); time.sleep(0.6)
if pcw()[shut0:]: fail("a window closed for an id not given to that phone: %r" % pcw()[shut0:])
a.send("n vt " + vid); time.sleep(0.6)
if pcw()[shut0:] != ["close 0xb9"]: fail("n vt: %r" % pcw()[shut0:])
# the window gone, the list is empty again (the file stays on the shelf: the phone is playing it; test_pc_view.sh)
clients(*base)
a.wait(lambda l: l == 'n view {"v":[]}')
# the same file started again is another showing, under an id of its own: the phone opens each id once
task(7302, 7004, home + "/films", "mpv", "film.mp4"); clients(*base, ("0xbb", 1, "mpv", 7302))
again = jn(a.wait(lambda l: l.startswith("n view ") and "film" in l and vid not in l))["v"]
if len(again) != 1 or not re.fullmatch(r"[A-Za-z0-9_-]{22,}", again[0]["id"]): fail("the same file again: %r" % again)
clients(*base); a.wait(lambda l: l == 'n view {"v":[]}')
a.send("n pin -"); other.send("n off"); a.pump(0.5); n = len(a.kind("term"))

# 7. n off: no more reads; the same for a pad that never said n on
a.send("n off"); a.pump(0.6); open(sb + "/calls", "w").close(); n = len(a.kind("term"))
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
print("sessions ok")
PY
kill -0 "$server" 2>/dev/null || fail "server died"
echo "ok: pc sessions"
