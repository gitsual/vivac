#!/usr/bin/env bash
set -Eeuo pipefail

# Which desktops need attention, on the PC side: Attention of vivac-pc-agents on its own, with a fake
# clock, a fake home (Claude sessions and transcripts) and a fake /proc (Codex processes, boot id).
# No pad, no kitty, no Hyprland, no network.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
bin="$repo_root/dotfiles/bridge/.local/bin"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-attention.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT

python3 -I - "$sandbox" "$bin" <<'PY'
import contextlib, importlib.machinery, importlib.util, io, json, os, stat, sys
sb, bindir = sys.argv[1:3]
def fail(m): print("FAIL: " + m); sys.exit(1)
loader = importlib.machinery.SourceFileLoader("agents", bindir + "/vivac-pc-agents")
spec = importlib.util.spec_from_loader("agents", loader)
agents = importlib.util.module_from_spec(spec); loader.exec_module(agents)
T0 = 1_800_000_000.0
class Clock:
    def __init__(self, t=T0): self.t = t
    def __call__(self): return self.t
def read(path): return json.load(open(path, encoding="utf-8"))
def mode(path): return stat.S_IMODE(os.stat(path).st_mode)
def put(path, body):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f: f.write(body)
def box(name):
    """A fresh state file path, home and /proc."""
    root = "%s/%s" % (sb, name)
    put(root + "/proc/sys/kernel/random/boot_id", "boot-a\n")
    os.makedirs(root + "/home", exist_ok=True)
    return root
def make(root, clock): return agents.Attention(root + "/state/attention.json", home=root + "/home", proc=root + "/proc", clock=clock)

# --- the store -----------------------------------------------------------------------------------
# first run: `since` is now, saved at once, readable by the user only; a restart does not move it
r = box("first"); clock = Clock()
make(r, clock)
path = r + "/state/attention.json"
if not os.path.exists(path): fail("no state file on first run")
if read(path) != {"v": 1, "since": T0, "claude": {}, "boot": "boot-a", "codex": {}}: fail("first run: %r" % read(path))
if mode(path) != 0o600: fail("mode %o" % mode(path))
if os.listdir(r + "/state") != ["attention.json"]: fail("temporary file left: %r" % os.listdir(r + "/state"))
clock.t = T0 + 100
at = make(r, clock)
if read(path)["since"] != T0: fail("a restart moved since")
# nothing changed, nothing written
ino = os.stat(path).st_ino
at.apply([], {}, set(), lambda: None); at.apply([], {}, set(), lambda: None)
if os.stat(path).st_ino != ino: fail("written without a change")

# a corrupt file or an unknown version is a first run
for n, body in enumerate(["{nope", "[]", '{"v":2,"since":1,"claude":{},"boot":"boot-a","codex":{}}',
                          '{"v":1,"since":"x","claude":{},"boot":"boot-a","codex":{}}',
                          '{"v":1,"since":1,"claude":{"a":"b"},"boot":"boot-a","codex":{}}',
                          '{"v":1,"since":1,"claude":{},"boot":"boot-a","codex":{"1:2":[3]}}']):
    r = box("bad%d" % n); path = r + "/state/attention.json"
    put(path, body)
    make(r, Clock(T0 + 7))
    if read(path) != {"v": 1, "since": T0 + 7, "claude": {}, "boot": "boot-a", "codex": {}}: fail("corrupt %d: %r" % (n, read(path)))
    if mode(path) != 0o600: fail("corrupt %d kept mode %o" % (n, mode(path)))

# a write that fails is logged once and never raises
r = box("readonly")
put(r + "/state", "a file where the folder should be")
err = io.StringIO()
with contextlib.redirect_stderr(err):
    at = make(r, Clock())
    at._save(); at._save()
    at.apply([], {}, set(), lambda: None)
if err.getvalue().count("not saved") != 1: fail("write failure log: %r" % err.getvalue())

# --- helpers for sessions ------------------------------------------------------------------------
import datetime
def iso(t): return datetime.datetime.fromtimestamp(t, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"
SID1, SID2 = "11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222"
def transcript(root, sid): return "%s/home/.claude/projects/p/%s.jsonl" % (root, sid)
def claude(root, pid, sid):
    put("%s/home/.claude/sessions/%d.json" % (root, pid), json.dumps({"sessionId": sid, "cwd": "/x"}))
    if not os.path.exists(transcript(root, sid)): put(transcript(root, sid), "")
def add(root, sid, kind, t=None, blocks=None, **extra):
    """One transcript entry, shaped like Claude's (ISO timestamp, message.content as a list of blocks)."""
    o = dict({"type": kind, "uuid": "u" * 8, "message": {"role": kind, "content": blocks or [{"type": "text", "text": "MARKER-secret"}]}}, **extra)
    if t is not None: o["timestamp"] = iso(t)
    with open(transcript(root, sid), "a", encoding="utf-8") as f: f.write(json.dumps(o) + "\n")
def reply(root, sid, t): add(root, sid, "assistant", t)
def meta(agent="claude", state="turn", pid=201, front=False, kitty=7001): return agents.Meta(agent, state, pid, front, kitty)
def scan(at, metas, pinned=(), focus=lambda: None):
    records = [{"w": w, "agent": m.agent, "state": m.state} for w, m in metas.items()]
    at.apply(records, metas, set(pinned), focus)
    for r in records:
        if set(r) - {"w", "agent", "state", "att"}: fail("apply added other keys: %r" % r)
    return {r["w"]: r.get("att") for r in records}
def one(at, **kw): return scan(at, {"0xa:1": meta(**kw)})["0xa:1"]
def fresh(name, sid=SID1, pid=201):
    """A box with one Claude session, its Attention, and the clock one hour after the first run."""
    r = box(name); clock = Clock()
    at = make(r, clock); claude(r, pid, sid); clock.t = T0 + 3600
    return r, clock, at

# --- Claude: a finished reply that was not seen --------------------------------------------------
r, clock, at = fresh("claude")
if one(at) is not None: fail("an empty transcript lit")
reply(r, SID1, T0 + 60)
if one(at) != "done": fail("an unseen reply did not light")
if one(at) != "done": fail("done was not kept")
# skipped entries do not hide the reply; other entry types neither
add(r, SID1, "assistant", T0 + 70, isSidechain=True, blocks=[{"type": "tool_use", "name": "x"}])
add(r, SID1, "user", T0 + 71, isMeta=True)
add(r, SID1, "user", T0 + 72, isCompactSummary=True)
add(r, SID1, "system", T0 + 73)
add(r, SID1, "queue-operation", T0 + 74)
if one(at) != "done": fail("sidechain/meta/summary/other entries hid the reply")
# only an idle prompt lights
for state in ("working", "", "needs"):
    if one(at, state=state) == "done": fail("done while %r" % state)
# an interruption, a prompt or a tool result after the reply: no finished turn
add(r, SID1, "user", T0 + 80, blocks=[{"type": "text", "text": "[Request interrupted by user]"}])
if one(at) is not None: fail("an interrupted turn lit")
reply(r, SID1, T0 + 90)
add(r, SID1, "assistant", T0 + 91, blocks=[{"type": "tool_use", "name": "Bash", "input": {}}])
if one(at) is not None: fail("a tool use lit")
for block in ({"type": "thinking", "thinking": "hm"}, {"type": "tool_result", "content": "x"}):
    reply(r, SID1, T0 + 92)
    add(r, SID1, "assistant" if block["type"] == "thinking" else "user", T0 + 93, blocks=[block])
    if one(at) is not None: fail("%s lit" % block["type"])
# a user entry whose content is a plain string
reply(r, SID1, T0 + 94)
add(r, SID1, "user", T0 + 95, blocks="typed text")
if one(at) is not None: fail("a typed prompt lit")
# a reply with no timestamp cannot be placed in time
add(r, SID1, "assistant")
if one(at) is not None: fail("a reply without a timestamp lit")
reply(r, SID1, T0 + 100)
if one(at) != "done": fail("a later reply did not light")
# a touched file does not change the reply's own time
r2, clock2, at2 = fresh("touched")
reply(r2, SID1, T0 - 50)  # before the first run
os.utime(transcript(r2, SID1), (T0 + 3000, T0 + 3000))
if one(at2) is not None: fail("a touched transcript lit an old reply")
# the reply lies before the last 64 KB, behind entries that do not count: the longer tail finds it
r3, clock3, at3 = fresh("long")
reply(r3, SID1, T0 + 60)
for _ in range(100): add(r3, SID1, "attachment", T0 + 61, blocks=[{"type": "text", "text": "x" * 1000}])
if one(at3) != "done": fail("a reply beyond 64 KB was not found")
# no session file, or no process: nothing
if one(at, pid=999) is not None or one(at, pid=None) is not None: fail("lit without a transcript")
# ask follows the screen for every agent; hermes and no agent are never done
for agent in ("claude", "codex", "hermes", "none"):
    if one(at, agent=agent, state="needs") != "ask": fail("%s needs is not ask" % agent)
for agent in ("hermes", "none"):
    if one(at, agent=agent) is not None: fail("%s lit done" % agent)
# the state file holds ids and times only
with open(r + "/state/attention.json", encoding="utf-8") as f:
    if "MARKER" in f.read(): fail("transcript text in the state file")

# --- Codex: a turn seen ending -------------------------------------------------------------------
def proc(root, pid, ticks):
    put("%s/proc/%d/stat" % (root, pid), "%d (codex (x)) S %s %d 0 0\n" % (pid, " ".join(["1"] * 18), ticks))
def codex(at, state, w="0xa:1", pid=301, **kw): return scan(at, {w: meta(agent="codex", state=state, pid=pid)}, **kw)[w]
def fresh_codex(name, ticks=5000):
    r = box(name); clock = Clock(); at = make(r, clock); proc(r, 301, ticks); clock.t = T0 + 3600
    return r, clock, at

r, clock, at = fresh_codex("codex")
if codex(at, "turn") is not None or codex(at, "turn") is not None: fail("a Codex first seen idle lit")
if codex(at, "working") is not None: fail("working lit")
if codex(at, "turn") != "done" or codex(at, "turn") != "done": fail("working then turn did not light and stay")
r, clock, at = fresh_codex("codex-restart")
codex(at, "working")
at = make(r, clock)  # a bridge restart while it works
if codex(at, "turn") != "done": fail("the working state did not survive a restart")
for middle in ("", "needs"):
    r, clock, at = fresh_codex("codex-mid%d" % len(middle))
    codex(at, "working")
    if codex(at, middle) == "done": fail("done while %r" % middle)
    if codex(at, "turn") != "done": fail("working, %r, turn did not light" % middle)
r, clock, at = fresh_codex("codex-needs")
if codex(at, "needs") != "ask" or codex(at, "turn") is not None: fail("needs then turn with no working lit")
# a reused window id is another process
r, clock, at = fresh_codex("codex-reuse")
codex(at, "working"); codex(at, "turn")
proc(r, 302, 9000)
if codex(at, "turn", pid=302) is not None: fail("a new session in the same window inherited done")
# pruning: the process is gone, or started at another time (the pid was reused), or the PC rebooted
def stored(root): return read(root + "/state/attention.json")["codex"]
r, clock, at = fresh_codex("codex-exit")
codex(at, "working"); codex(at, "turn")
if list(stored(r)) != ["301:5000"]: fail("codex key: %r" % stored(r))
os.unlink(r + "/proc/301/stat"); scan(at, {})
if stored(r): fail("an exited process was kept: %r" % stored(r))
r, clock, at = fresh_codex("codex-pid")
codex(at, "working"); proc(r, 301, 7777); scan(at, {})
if stored(r): fail("a reused pid kept the entry: %r" % stored(r))
r, clock, at = fresh_codex("codex-boot")
codex(at, "working"); codex(at, "turn")
put(r + "/proc/sys/kernel/random/boot_id", "boot-b\n")
at = make(r, clock)
if codex(at, "turn") is not None or stored(r) or read(r + "/state/attention.json")["boot"] != "boot-b": fail("an entry survived a reboot")
# no /proc entry for the pid: nothing is stored
r, clock, at = fresh_codex("codex-noproc")
codex(at, "working", pid=888)
if stored(r): fail("stored a process that is not there")
print("attention ok")
PY
echo "ok: pc attention"
