#!/usr/bin/env bash
set -Eeuo pipefail

# The agent classifier of the phone's sessions page (vivac-pc-agents): which agent runs in a
# kitty window (from `kitty @ ls`, never the title) and what it is doing (from the screen
# text), checked against the fixtures in tests/data/pc-agents. Pure: no kitty, no
# Hyprland, no network, no graphical session.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-pc-agents"
fixtures="$repo_root/tests/data/pc-agents"
[[ -f "$tool" ]] || {
	printf 'vivac-pc-agents is missing: %s\n' "$tool" >&2
	exit 1
}

python3 -I - "$tool" "$fixtures" <<'PY'
import glob, hashlib, importlib.machinery, importlib.util, json, os, re, subprocess, sys

tool, fixtures = sys.argv[1:3]
loader = importlib.machinery.SourceFileLoader("vivac_pc_agents", tool)
spec = importlib.util.spec_from_loader("vivac_pc_agents", loader)
mod = importlib.util.module_from_spec(spec)
loader.exec_module(mod)

fails = []
def check(cond, msg):
    if not cond:
        fails.append(msg)

def ask_id(agent, q, cmd, labels):
    return hashlib.sha1("\x1f".join([agent, q, cmd, *labels]).encode()).hexdigest()[:8]

KEY = re.compile(r"^([0-9a-z]|esc|enter)$")

# --- every screen fixture equals its .expect.json -------------------------------------------
screens = sorted(glob.glob(os.path.join(fixtures, "*.txt")))
check(len(screens) >= 18, "expected at least 18 screen fixtures, found %d" % len(screens))
ids = {}
for path in screens:
    name = os.path.basename(path)[:-4]
    expect = json.load(open(os.path.join(fixtures, name + ".expect.json")))
    check(expect.get("origin") in ("real-derived", "synthetic"), name + ": origin must be real-derived or synthetic")
    text = open(path, encoding="utf-8").read()
    state, ask, last = mod.classify(expect["agent"], text)
    check(state == expect["state"], "%s: state %r != %r" % (name, state, expect["state"]))
    check(last == expect["last"], "%s: last %r != %r" % (name, last, expect["last"]))
    want = expect["ask"]
    if want is None:
        check(ask is None, "%s: ask must be None, got %r" % (name, ask))
        continue
    check(ask is not None, name + ": ask missing")
    if ask is None:
        continue
    check(ask["q"] == want["q"], "%s: q %r != %r" % (name, ask["q"], want["q"]))
    check(ask["cmd"] == want["cmd"], "%s: cmd %r != %r" % (name, ask["cmd"], want["cmd"]))
    check(ask["opts"] == want["opts"], "%s: opts %r != %r" % (name, ask["opts"], want["opts"]))
    check(all(KEY.match(o["k"]) for o in ask["opts"]), name + ": k outside the allowed pattern")
    check(len(ask["opts"]) <= 4, name + ": more than 4 options")
    check(re.fullmatch(r"[0-9a-f]{8}", ask["id"]) is not None, name + ": id is not 8 hex digits")
    check(ask["id"] == ask_id(expect["agent"], ask["q"], ask["cmd"], [o["label"] for o in ask["opts"]]),
          name + ": id is not sha1(agent, q, cmd, labels)[:8]")
    ids[name] = ask["id"]

# the same prompt keeps its id; different prompts do not share one
check(len(set(ids.values())) == len(ids), "two different prompts share an ask.id: %r" % ids)
bash = open(os.path.join(fixtures, "claude-bash-permission.txt"), encoding="utf-8").read()
check(mod.classify("claude", bash)[1]["id"] == mod.classify("claude", bash)[1]["id"], "ask.id is not stable")

# an ANSI-coloured copy of a screen classifies the same
coloured = "\x1b[1;32m" + bash.replace("Do you want", "\x1b[0mDo you want") + "\x1b[0m"
check(mod.classify("claude", coloured)[:2] == mod.classify("claude", bash)[:2], "ANSI codes change the result")

# --- the decoy and unknown screens never become needs ---------------------------------------
for name in ("claude-decoy", "claude-decoy-far", "claude-unknown", "hermes-idle", "hermes-working"):
    text = open(os.path.join(fixtures, name + ".txt"), encoding="utf-8").read()
    agent = json.load(open(os.path.join(fixtures, name + ".expect.json")))["agent"]
    check(mod.classify(agent, text)[0] != "needs", name + " must not be needs")
check(mod.classify("none", bash) == ("", None, ""), "agent none must classify to an empty state")
check(mod.classify("claude", "")[0] == "", "empty screen must be unknown")

# --- limits ---------------------------------------------------------------------------------
many = "\n".join(
    ["x" * 200, "y" * 200, "z" * 200, "Do you want to " + "q" * 200 + "?"] +
    ["  %d. %s" % (i, "label" * 30) for i in range(1, 7)])
state, ask, last = mod.classify("claude", many)
check(state == "needs" and ask is not None, "long prompt must stay needs with an ask")
if ask:
    check(len(ask["q"]) <= 120 and len(ask["cmd"]) <= 400, "q/cmd limits")
    check(len(ask["opts"]) == 4 and all(len(o["label"]) <= 60 for o in ask["opts"]), "option limits")
check(len(last) <= 120, "last must be at most 120 characters")
long_last = "y" * 300 + "\n" + "─" * 40 + "\n❯\u00a0\n" + "─" * 40
check(len(mod.classify("claude", long_last)[2]) == 120, "last must be cut to 120")

# --- agent_of over the kitty ls fixtures ----------------------------------------------------
lists = sorted(glob.glob(os.path.join(fixtures, "ls-*.json")))
lists = [p for p in lists if not p.endswith(".expect.json")]
check(len(lists) == 4, "expected ls-claude/codex/hermes/shell, found %d" % len(lists))
for path in lists:
    name = os.path.basename(path)[:-5]
    expect = json.load(open(os.path.join(fixtures, name + ".expect.json")))["agents"]
    seen = {}
    for osw in json.load(open(path)):
        for tab in osw["tabs"]:
            for w in tab["windows"]:
                seen[str(w["id"])] = mod.agent_of(w)
    check(seen == expect, "%s: agents %r != %r" % (name, seen, expect))
check(mod.agent_of({}) == "none" and mod.agent_of({"foreground_processes": [{}]}) == "none", "agent_of on junk")
check(mod.agent_of({"foreground_processes": [{"cmdline": "claude"}]}) == "none", "agent_of on a non-list cmdline")
check(mod.agent_of({"title": "claude", "foreground_processes": [{"cmdline": ["bash"]}]}) == "none", "the title must not decide")

# --- the CLI prints the same result as JSON ---------------------------------------------------
r = subprocess.run([sys.executable, "-I", tool, "classify", "claude"], input=bash.encode(), capture_output=True)
check(r.returncode == 0, "classify CLI failed: %r" % r.stderr[-200:])
out = json.loads(r.stdout or b"{}")
check(out.get("state") == "needs" and out.get("ask", {}).get("opts", [{}])[0].get("k") == "1", "classify CLI output: %r" % out)
r = subprocess.run([sys.executable, "-I", tool, "classify", "emacs"], input=b"x", capture_output=True)
check(r.returncode != 0, "classify CLI must refuse an unknown agent")

# --- a new session opens on the live Wayland socket, not a stale one ---------------------------
import socket, tempfile
rt = tempfile.mkdtemp()
dead = socket.socket(socket.AF_UNIX); dead.bind(os.path.join(rt, "wayland-2")); dead.close()  # a file nobody listens on
live = socket.socket(socket.AF_UNIX); live.bind(os.path.join(rt, "wayland-1")); live.listen(1)
env = mod.wayland_env({"XDG_RUNTIME_DIR": rt, "WAYLAND_DISPLAY": "wayland-2", "PATH": "/x"})
check(env.get("WAYLAND_DISPLAY") == "wayland-1", "stale WAYLAND_DISPLAY not replaced: %r" % env.get("WAYLAND_DISPLAY"))
check(env.get("PATH") == "/x", "wayland_env must keep the rest of the environment")
env = mod.wayland_env({"XDG_RUNTIME_DIR": rt, "WAYLAND_DISPLAY": "wayland-1"})
check(env.get("WAYLAND_DISPLAY") == "wayland-1", "a live WAYLAND_DISPLAY must stay")
live.close()
env = mod.wayland_env({"XDG_RUNTIME_DIR": rt, "WAYLAND_DISPLAY": "wayland-2"})
check(env.get("WAYLAND_DISPLAY") == "wayland-2", "with no live socket the value must be left alone: %r" % env)
check(mod.wayland_env({"WAYLAND_DISPLAY": "wayland-9"}).get("WAYLAND_DISPLAY") == "wayland-9", "no XDG_RUNTIME_DIR: left alone")

# --- an agent started through a shell wrapper (bash -lc 'claude ...; exec bash') is still that agent ---------
fg = [{"cmdline": ["bash", "-lc", "claude --resume x; exec bash"]}, {"cmdline": ["claude", "--resume", "x"]},
      {"cmdline": ["/usr/bin/python3", "/home/u/.claude/mcp/local-llm.py"]}, {"cmdline": ["node", "/x/mcp-server.cjs"]}]
check(mod.agent_of({"foreground_processes": fg}) == "claude", "wrapped claude: %r" % mod.agent_of({"foreground_processes": fg}))
check(mod.agent_of({"foreground_processes": fg[:1]}) == "none", "the wrapper alone (claude gone) is no agent")
check(mod.agent_of({"foreground_processes": fg[2:]}) == "none", "its helpers alone are no agent")

# --- the terminal split: output above, the typed prompt, the status rows below ------------------
rule = "\u2500" * 60
idle = [l for l in open(os.path.join(fixtures, "claude-idle.txt"), encoding="utf-8").read().splitlines() if l.strip()]
idle = [l.rstrip() for l in idle]
body, typed, foot = mod.split_term("claude", idle)
check(typed == "", "an empty prompt is an empty input: %r" % typed)
check(body and "tokens" not in body[-1] and not any(l.startswith(rule[:3]) for l in body[-3:]), "the token count and the box are not output: %r" % body[-3:])
check(body[-1].endswith("(turn off recaps in /config)"), "the output ends where the agent's words end: %r" % body[-1])
check(foot == ["Opus 5.5 \u2502 proj \u2588\u2588\u2588\u2588\u2588\u2588\u2588\u2588\u2591\u2591 80%", "\u23f5\u23f5 bypass permissions on (shift+tab to cycle)"], "status rows: %r" % foot)
lines = ["\u25cf done", rule, "\u276f\u00a0hola que tal esto es", "  una prueba larga", rule, "  Opus 5.5"]
check(mod.split_term("claude", lines) == (["\u25cf done"], "hola que tal esto es una prueba larga", ["Opus 5.5"]), "a wrapped prompt is one input: %r" % (mod.split_term("claude", lines),))
menu = ["Do you want to proceed?", rule, "\u276f 1. Yes", "  2. No", rule]
check(mod.split_term("claude", menu) == (menu, None, []), "a permission menu is not an input box")
check(mod.split_term("claude", ["a", "b"]) == (["a", "b"], None, []), "no box: all output, no input")
check(mod.split_term("codex", ["\u203a hi"]) == (["\u203a hi"], None, []), "codex has no input split yet")

# --- an edit: N backspaces then the text, as one write -------------------------------------------
check(mod.edit_bytes(3, "ab") == b"\x7f\x7f\x7fab", "edit bytes: %r" % mod.edit_bytes(3, "ab"))
check(mod.edit_bytes(0, "\u00f1 x ") == "\u00f1 x ".encode(), "spaces and accents kept")
check(mod.edit_bytes(2, "") == b"\x7f\x7f", "deleting only")
check(mod.edit_bytes(-1, "a") is None and mod.edit_bytes(mod.EDIT_MAX + 1, "") is None, "a bad count is refused")
check(mod.edit_bytes(0, "a\x1bb") is None and mod.edit_bytes(0, "a\nb") is None, "control characters are refused")
check(mod.edit_bytes(0, "") is None, "an empty edit is nothing to send")

# --- the trust dialog of a session the phone opened: read, and accepted only for that folder ---------------
TRUST = """──────────────────────────────────────────────────────────────────────────────
 Trust this folder?

 /home/u/proj

 Files here can run code without asking. Learn more

 ❯ No, exit
   Yes, I trust this folder

 enter to confirm · esc to cancel
"""
check(mod.trust_prompt(TRUST) == "/home/u/proj", "trust_prompt: %r" % mod.trust_prompt(TRUST))
check(mod.trust_prompt(TRUST.replace("❯ No, exit", "  No, exit").replace("   Yes, I", " ❯ Yes, I")) is None,
      "cursor already on Yes: one down would wrap, so not read as answerable")
check(mod.trust_prompt("Trust this folder? said someone\n❯ hello") is None, "a mention is no dialog")
check(mod.trust_prompt("") is None and mod.trust_prompt(None) is None, "nothing on screen")
sent = []
mod._kitty = lambda path, args, kitty=None, stdin=None, timeout=0: sent.append(args[-1]) or ""
screens = [TRUST]
mod.read_screen = lambda t: screens[0]
t = mod.Target("0xa1", 3, "/run/k", "claude", "kitty")
check(mod.accept_trust(t, "/home/u/other") is False and sent == [], "another folder must not be accepted: %r" % sent)
check(mod.accept_trust(t, "/home/u/proj") is True and sent == ["down", "enter"], "keys sent: %r" % sent)

# --- Claude's permission mode, read from its footer (real strings of 2.1.355) and cycled with shift+tab -----------
FOOT = "─────\n❯ \n─────\n  Opus 5.6 │ proj\n  %s · ← 2 agents\n"
MODES = {"auto": "⏵⏵ auto mode on (shift+tab to cycle)", "manual": "⏸ manual mode on",
         "edits": "⏵⏵ accept edits on (shift+tab to cycle)", "plan": "⏸ plan mode on (shift+tab to cycle)",
         "bypass": "⏵⏵ bypass permissions on (shift+tab to cycle) · esc to interrupt"}
for name, foot in MODES.items():
    check(mod.foot_mode(FOOT % foot) == name, "foot_mode %s: %r" % (name, mod.foot_mode(FOOT % foot)))
check(mod.foot_mode(FOOT % "? for shortcuts") is None, "no mode row: unknown")
check(mod.foot_mode("● I turned plan mode on (shift+tab to cycle) for you\n" + FOOT % MODES["auto"]) == "auto",
      "only the last rows count, not a reply that quotes a footer")
check(mod.foot_mode("") is None and mod.foot_mode(None) is None, "nothing on screen")
# Claude lists its agents under the footer (seen on 2.1.357): the mode row is then far from the last rows
PANEL = "\n  ● main\n" + "".join("  ◯ horma-%d  Horma part %d\n" % (i, i) for i in range(8))
check(mod.foot_mode(FOOT % MODES["bypass"] + PANEL) == "bypass", "the mode above the list of agents: %r" % mod.foot_mode(FOOT % MODES["bypass"] + PANEL))
body, typed, foot = mod.split_term("claude", (FOOT % MODES["bypass"] + PANEL).split("\n"))
check(typed == "" and foot == ["Opus 5.6 │ proj", MODES["bypass"] + " · ← 2 agents"], "the list of agents is no status row: %r" % foot)

cycle = ["auto", "manual", "edits", "plan"]
at = [0]
pressed = []
def fake_kitty(path, args, kitty=None, stdin=None, timeout=0):
    pressed.append(args[-1])
    if args[-1] == "shift+tab":
        at[0] = (at[0] + 1) % len(cycle)
    return b""
mod._kitty = fake_kitty
mod.read_screen = lambda t: FOOT % MODES[cycle[at[0]]]
mod.MODE_SETTLE = 0.0
check(mod.set_mode(t, "plan") is True and cycle[at[0]] == "plan" and pressed == ["shift+tab"] * 3,
      "auto to plan is three presses: %r" % pressed)
pressed.clear()
check(mod.set_mode(t, "plan") is True and pressed == [], "already there: nothing pressed")
check(mod.set_mode(t, "bypass") is False and cycle[at[0]] == "plan" and len(pressed) == 4,
      "a mode out of the cycle goes round once and stops where it started: %r" % pressed)
pressed.clear()
check(mod.set_mode(t, "nonsense") is False and pressed == [], "an unknown mode presses nothing")
mod.read_screen = lambda t: FOOT % "? for shortcuts"
check(mod.set_mode(t, "plan") is False and pressed == [], "an unreadable footer presses nothing")

# --- the conversation of a Claude window, from its transcript: prompts, replies and tool calls, nothing else --------
def jl(**o):
    return json.dumps(o)
LOG = [
    jl(type="permission-mode", permissionMode="default"),
    jl(type="user", uuid="u1aaaaaa-0", message={"role": "user", "content": "fix the <b>bug</b>\n<system-reminder>secret</system-reminder>"}),
    jl(type="assistant", uuid="a1bbbbbb-0", message={"role": "assistant", "content": [{"type": "thinking", "thinking": "hmm"}, {"type": "text", "text": "Looking."}]}),
    jl(type="assistant", uuid="a2cccccc-0", message={"role": "assistant", "content": [{"type": "tool_use", "name": "Bash", "input": {"command": "git status\nls", "description": "Show status"}}]}),
    jl(type="user", uuid="r1dddddd-0", message={"role": "user", "content": [{"type": "tool_result", "content": "clean"}]}),
    jl(type="assistant", uuid="a3eeeeee-0", isSidechain=True, message={"role": "assistant", "content": [{"type": "text", "text": "subagent"}]}),
    jl(type="user", uuid="m1ffffff-0", isMeta=True, message={"role": "user", "content": "meta"}),
    jl(type="user", uuid="c1000000-0", message={"role": "user", "content": "<command-name>/clear</command-name>\n<command-args></command-args>"}),
    jl(type="user", uuid="c2000000-0", message={"role": "user", "content": "<local-command-stdout>done</local-command-stdout>"}),
    jl(type="user", uuid="s1000000-0", isCompactSummary=True, message={"role": "user", "content": "This session is being continued"}),
    "{not json",
    jl(type="assistant", uuid="a4111111-0", message={"role": "assistant", "content": [{"type": "tool_use", "name": "Edit", "input": {"file_path": "/x/y.kt"}}, {"type": "text", "text": "Done."}]}),
]
h = mod.history(LOG)
check(h == [
    {"id": "u1aaaaaa", "r": "u", "t": "fix the <b>bug</b>"},
    {"id": "a1bbbbbb", "r": "a", "t": "Looking."},
    {"id": "a2cccccc", "r": "t", "t": "Bash · Show status"},
    {"id": "c1000000", "r": "u", "t": "/clear"},
    {"id": "a4111111", "r": "t", "t": "Edit · /x/y.kt"},
    {"id": "a4111111.1", "r": "a", "t": "Done."},
], "history: %r" % h)
long = [jl(type="user", uuid="%08x-0" % i, message={"role": "user", "content": "p%d " % i + "x" * 3000}) for i in range(40)]
h = mod.history(long)
check(len(h) <= mod.HIST_ITEMS and sum(len(e["t"]) for e in h) <= mod.HIST_CHARS and h[-1]["t"].startswith("p39 "),
      "history keeps the newest within its limits: %d items" % len(h))
check(all(len(e["t"]) <= mod.HIST_TEXT for e in h), "each text is cut")

# --- the caps, in UTF-16 units (what the phone counts), and the encoded frame it accepts ---------------------------
def units(s):
    return len(s.encode("utf-16-le")) // 2
def reply(uid, text):
    return jl(type="assistant", uuid=uid, message={"role": "assistant", "content": [{"type": "text", "text": text}]})
def one(text):
    return mod.history([reply("e0000000-0", text)])[0]["t"]
def frame(entries):  # the JSON of `n hist`, as vivac-pc-pad encodes it
    return json.dumps({"w": "0x55d5c0ffee00:4294967295", "all": entries}, separators=(",", ":"), ensure_ascii=False)
check((mod.HIST_TEXT, mod.HIST_CHARS, mod.HIST_WIRE, mod.HIST_ITEMS) == (12000, 48000, 120000, 80), "the caps")
check(one("y" * 10000) == "y" * 10000, "a 10,000-unit reply arrives whole")
check(one("y" * 12000) == "y" * 12000, "a reply at the cap is not cut")
check(one("y" * 20000) == "y" * 11999 + "\u2026", "over the cap: cut, the marker inside the cap")
e = one("\U0001f600" * 7000)
check(e == "\U0001f600" * 5999 + "\u2026" and units(e) <= 12000, "emoji are cut by units, never halved: %d" % units(e))
e = one("y" + "\U0001f600" * 7000)
check(e == "y" + "\U0001f600" * 5999 + "\u2026" and units(e) == 12000, "an odd offset fills the cap exactly: %d" % units(e))
check(one("a\ud800b\udc00c") == "a\ufffdb\ufffdc", "lone surrogates become U+FFFD")
h = mod.history([reply("x\ud800\udfff\ud800yzw-0", "ok \ud800")])
check(h and frame(h).encode() and "\ud800" not in h[0]["id"], "a broken id can still be encoded: %r" % h)
h = mod.history([reply("%08x-0" % i, "%d " % i + "\U0001f600" * 5000) for i in range(20)])
check(units("".join(x["t"] for x in h)) <= mod.HIST_CHARS and len(h) == 4 and h[-1]["id"] == "00000013", "the total is counted in units: %d" % len(h))
h = mod.history([reply("%08x-0" % i, "z") for i in range(100)])
check(len(h) == 80 and h[-1]["id"] == "00000063", "at most 80 entries")
# worst case: everything that grows when encoded, in text and ids, plus control characters that would escape to \uXXXX
nasty = '"\\\n\t\U0001f600\ud800\x01\x1b\u2028q'
worst = [reply("\x01\x02\x03\x04\x05\x06\x07%d-0" % (i % 10), nasty * (1 + (i % 3) * 1500)) for i in range(120)]
h = mod.history(worst)
f = frame(h)
check(units("n hist " + f + "\n") <= mod.HIST_WIRE and f.encode() and h[-1]["id"].endswith("9"), "worst-case frame: %d" % units(f))
# the encoded budget is a guard of its own: with the text total out of the way, it still holds and keeps the newest
kept_chars, mod.HIST_CHARS = mod.HIST_CHARS, 10 ** 9
h = mod.history([reply("%08x-0" % i, '"\\' * 6000 + "x") for i in range(30)])
check(len(h) == 4 and h[-1]["id"] == "0000001d" and units("n hist " + frame(h) + "\n") <= mod.HIST_WIRE, "the frame budget holds alone: %d" % len(h))
mod.HIST_CHARS = kept_chars
# an installed phone keeps 4000 characters per entry and rejects a JSON over 131072
h = mod.history([reply("%08x-0" % i, "\U0001f600" * 9000) for i in range(80)])
check(units(frame(h)) <= 131072 and h and all(x["id"] and x["r"] == "a" and x["t"][:4000].strip() for x in h), "an installed phone takes the frame")

import tempfile
home = tempfile.mkdtemp()
os.makedirs(os.path.join(home, ".claude", "sessions"))
os.makedirs(os.path.join(home, ".claude", "projects", "-x-proj"))
sid = "3f1b4f8c-0f99-47db-b8e2-14d3b9845f26"
json.dump({"pid": 4242, "sessionId": sid, "cwd": "/x/proj"}, open(os.path.join(home, ".claude", "sessions", "4242.json"), "w"))
log = os.path.join(home, ".claude", "projects", "-x-proj", sid + ".jsonl")
check(mod.transcript_path(4242, home) is None, "no transcript yet: None")
open(log, "w").write("\n".join(LOG) + "\n")
check(mod.transcript_path(4242, home) == log, "transcript_path: %r" % mod.transcript_path(4242, home))
check(mod.transcript_path(9999, home) is None and mod.transcript_path(None, home) is None, "an unknown pid has none")
json.dump({"pid": 4243, "sessionId": "../../etc/passwd", "cwd": "/"}, open(os.path.join(home, ".claude", "sessions", "4243.json"), "w"))
check(mod.transcript_path(4243, home) is None, "a session id that is no uuid is refused")
check([e["id"] for e in mod.read_history(log)] == [e["id"] for e in mod.history(LOG)], "read_history reads the file")
big = os.path.join(home, "big.jsonl")
with open(big, "w") as f:
    f.write("x" * (mod.HIST_TAIL + 10) + "\n")
    f.write("\n".join(LOG) + "\n")
check([e["id"] for e in mod.read_history(big)] == [e["id"] for e in mod.history(LOG)], "only the tail of a big file is read")
check(mod.read_history(os.path.join(home, "missing.jsonl")) is None, "a missing file gives None")

# --- the agents a Claude session launched: each a transcript of its own beside the session's, with a name -----------
import time
check(mod.subagents(log) == [], "no agents yet")
subs = os.path.join(log[:-len(".jsonl")], "subagents")
os.makedirs(subs)
SUB = [jl(type="user", uuid="s1aaaaaa-0", isSidechain=True, agentId="ab", message={"role": "user", "content": "do the part"}),
       jl(type="assistant", uuid="s2bbbbbb-0", isSidechain=True, agentId="ab", message={"role": "assistant", "content": [{"type": "text", "text": "Done."}]})]
def sub(aid, meta=None, age=0):
    p = os.path.join(subs, "agent-%s.jsonl" % aid)
    open(p, "w").write("\n".join(SUB) + "\n")
    os.utime(p, (time.time() - age,) * 2)
    if meta is not None:
        open(os.path.join(subs, "agent-%s.meta.json" % aid), "w").write(meta if isinstance(meta, str) else json.dumps(meta))
sub("ahorma-b-c649a13fb9673527", {"name": "horma-b", "description": "Part B\x1b[31m " + "x" * 200}, age=50)
sub("ahorma-a-f9725720b95266f7", {"name": "horma-a", "description": "Part A"}, age=100)
sub("a1b2c3", "not json", age=10)
sub("bad id!", {"name": "x"})
open(os.path.join(subs, "notes.txt"), "w").write("x")
got = mod.subagents(log)
check([a["i"] for a in got] == ["a1b2c3", "ahorma-a-f9725720b95266f7", "ahorma-b-c649a13fb9673527"], "agents, by name, only real ones: %r" % got)
check(got[1] == {"i": "ahorma-a-f9725720b95266f7", "name": "horma-a", "desc": "Part A"}, "an agent: %r" % got[1])
check(got[2]["desc"].startswith("Part B") and "\x1b" not in got[2]["desc"] and len(got[2]["desc"]) <= mod.SUB_TEXT, "a description is cleaned and cut")
check(got[0] == {"i": "a1b2c3", "name": "a1b2c3", "desc": ""}, "an agent without readable meta goes by its id: %r" % got[0])
for i in range(40):
    sub("extra%02d" % i, {"name": "e%d" % i}, age=5)
check(len(mod.subagents(log)) == mod.SUB_MAX, "at most SUB_MAX agents")
check(mod.subagent_path(log, "ahorma-a-f9725720b95266f7") == os.path.join(subs, "agent-ahorma-a-f9725720b95266f7.jsonl"), "subagent_path")
check(mod.subagent_path(log, "../x") is None and mod.subagent_path(log, "nope") is None and mod.subagent_path(None, "a1b2c3") is None, "no path for what is not there")
check(mod.history(SUB) == [], "a session's own conversation leaves its agents out")
check([(e["r"], e["t"]) for e in mod.history(SUB, side=True)] == [("u", "do the part"), ("a", "Done.")], "an agent's conversation: %r" % mod.history(SUB, side=True))
check([e["t"] for e in mod.read_talk(mod.subagent_path(log, "a1b2c3"), side=True)[0]] == ["do the part", "Done."], "read_talk of an agent")

# --- the prompts waiting in Claude's queue, from the queue operations of its transcript ----------------------------
def qop(op, content=None):
    return jl(type="queue-operation", operation=op, **({} if content is None else {"content": content}))
check(mod.queued(LOG) == [], "no queue operations: nothing waits")
QUEUE = [qop("enqueue", "one"), qop("enqueue", "two\n<system-reminder>x</system-reminder>"), "{not json", qop("enqueue", "three")]
check(mod.queued(QUEUE) == ["one", "two", "three"], "enqueue: %r" % mod.queued(QUEUE))
check(mod.queued(QUEUE + [qop("dequeue")]) == ["two", "three"], "dequeue takes the oldest")
check(mod.queued(QUEUE + [qop("remove", "two\n<system-reminder>x</system-reminder>")]) == ["one", "three"], "remove takes that one")
check(mod.queued(QUEUE + [qop("remove", "gone")]) == ["one", "two", "three"], "removing what is not there changes nothing")
check(mod.queued(QUEUE + [qop("popAll", "one\ntwo\nthree"), qop("enqueue", "edited")]) == ["edited"], "popAll empties it (the person took them back to edit)")
check(mod.queued([qop("dequeue"), qop("enqueue", "late")]) == ["late"], "a dequeue whose enqueue is before the tail is ignored")
check(mod.queued([qop("enqueue", [{"type": "text", "text": "blocks"}]), qop("enqueue", 7), qop("enqueue", "  ")]) == ["blocks"], "content blocks are read; other content waits unseen")
many = mod.queued([qop("enqueue", "q%d " % i + "\U0001f600" * 5000) for i in range(20)])
check(len(many) == mod.QUEUE_ITEMS and many[-1].startswith("q19 ") and all(units(t) <= mod.QUEUE_TEXT for t in many), "the newest few, each cut: %d" % len(many))
open(log, "a").write(qop("enqueue", "waiting") + "\n")
check(mod.read_talk(log) == (mod.history(LOG), ["waiting"]), "read_talk reads the conversation and the queue")
check(mod.read_talk(os.path.join(home, "missing.jsonl")) is None, "a missing file gives None")

PLACEHOLDER = '● done\n─────\n❯ Try "create a util logging.py that…"\n─────\n  Opus 5.6 │ proj\n'
check(mod.split_term("claude", mod._clean(PLACEHOLDER))[1] == "", "Claude's grey example in an empty box is no typed text: %r" % (mod.split_term("claude", mod._clean(PLACEHOLDER))[1],))
check(mod.split_term("claude", mod._clean(PLACEHOLDER.replace("Try ", "please Try ")))[1].startswith("please"), "real text that mentions Try stays")
# --- Claude's model and context, from its footer, and the model picker of /model (real 2.1.355 screens) -----------
check(mod.foot_model(["Opus 5.5 │ hipurbia ██░░░░░░░░ 29%", "⏵⏵ bypass permissions on"]) == ("Opus 5.5", 29), "model and context")
check(mod.foot_model(["Opus 5.6 │ trust-probe", "⏸ manual mode on"]) == ("Opus 5.6", None), "model without context")
check(mod.foot_model(["⏵⏵ auto mode on (shift+tab to cycle) · ← 2 agents"]) == (None, None), "no model row")
check(mod.foot_model([]) == (None, None), "no footer")
PICKER = """  Select model
  Your pick is the default for new sessions. For other models, use --model.

    1.  Default (recommended)  Opus 5.6 · For complex work and everyday tasks
  ❯ 2.  Opus 5.6 ✔             For complex work and everyday tasks
    3.  Opus 5.5               For complex work and everyday tasks
    4.  Fable 5.2              For your toughest challenges
    5.  Sonnet 5.6             Most efficient for simpler tasks
    7.  Haiku 5.5              Fastest for quick answers
    ▸   More models

  ↑/↓ to navigate · s to use this session only · enter to save · esc to cancel
"""
check(mod.model_menu(PICKER) == (1, ["Default", "Opus 5.6", "Opus 5.5", "Fable 5.2", "Sonnet 5.6", "Haiku 5.5"]),
      "model_menu: %r" % (mod.model_menu(PICKER),))
check(mod.model_menu("❯ 1. hello\n") is None and mod.model_menu("") is None, "no picker on screen")

IDLE = "● done\n─────\n❯ \n─────\n  Opus 5.6 │ proj\n  ⏸ manual mode on\n"
class Fake:
    """A Claude window: typing /model then Enter opens the picker, up/down move its cursor, s or esc close it."""
    def __init__(self, typed=""):
        self.open, self.cursor, self.typed, self.keys, self.text = False, 1, typed, [], []
    def screen(self, t):
        if not self.open:
            return IDLE.replace("❯ ", "❯ " + self.typed)
        rows = PICKER.splitlines()
        out = []
        n = 0
        for r in rows:
            if re.match(r"^\s*(❯\s*)?\d+\.", r):
                r = ("  ❯ " if n == self.cursor else "    ") + re.sub(r"^\s*(❯\s*)?", "", r)
                n += 1
            out.append(r)
        return "\n".join(out) + "\n"
    def kitty(self, path, args, kitty=None, stdin=None, timeout=0):
        if args[0] == "send-text":
            self.text.append(stdin.decode())
            self.typed += stdin.decode()
        elif args[0] == "send-key":
            k = args[-1]
            self.keys.append(k)
            if k == "enter" and self.typed == "/model":
                self.open, self.typed, self.cursor = True, "", 1
            elif self.open and k == "down":
                self.cursor = min(self.cursor + 1, 5)
            elif self.open and k == "up":
                self.cursor = max(self.cursor - 1, 0)
            elif self.open and k in ("s", "escape"):
                self.open = False
        return b""
f = Fake()
mod._kitty, mod.read_screen, mod.MODEL_SETTLE = f.kitty, f.screen, 0.0
check(mod.list_models(t) == ["Default", "Opus 5.6", "Opus 5.5", "Fable 5.2", "Sonnet 5.6", "Haiku 5.5"] and not f.open
      and f.text == ["/model"] and f.keys == ["enter", "escape"], "list_models: %r %r" % (f.text, f.keys))
f = Fake()
mod._kitty, mod.read_screen = f.kitty, f.screen
check(mod.set_model(t, "Sonnet 5.6") is True and f.keys == ["enter", "down", "down", "down", "s"] and not f.open,
      "set_model goes down to it and takes it for this session only: %r" % f.keys)
f = Fake()
mod._kitty, mod.read_screen = f.kitty, f.screen
check(mod.set_model(t, "Default") is True and f.keys == ["enter", "up", "s"], "set_model up: %r" % f.keys)
f = Fake()
mod._kitty, mod.read_screen = f.kitty, f.screen
check(mod.set_model(t, "Gpt 9") is False and f.keys == ["enter", "escape"] and not f.open, "an unknown model closes the picker: %r" % f.keys)
f = Fake(typed="half a prompt")
mod._kitty, mod.read_screen = f.kitty, f.screen
check(mod.set_model(t, "Opus 5.5") is False and mod.list_models(t) is None and f.keys == [] and f.text == [],
      "a prompt with text in it is never touched")
mod.read_screen = lambda t: fixture_screen if False else "● Working… (3s · esc to interrupt)\n"
check(mod.list_models(t) is None, "no idle prompt box: nothing typed")

win = {"id": 3, "foreground_processes": [{"pid": 10, "cmdline": ["bash"]}, {"pid": 11, "cmdline": ["claude", "--x"]}]}
check(mod.agent_pid(win) == 11, "agent_pid: %r" % mod.agent_pid(win))
check(mod.agent_pid({"id": 3, "foreground_processes": [{"pid": 10, "cmdline": ["bash"]}]}) is None, "no agent, no pid")

# --- Claude's list of agents with the keys (seen on 2.1.357): its hint row takes the mode row's place, and there a
# typed "x" stops an agent. The hint is no status row, Esc gives the keys back to the prompt, and one agent is stopped
# by walking the list down to its row.
HEAD = "● done\n─────\n❯ \n─────\n  Fable 5.2 │ proj ██ 83%\n"
def panel(foot, sel, names=("alpha", "beta")):
    rows = ["● main"] + ["◯ %s  Does %s things      20s · ↓ 3k tokens" % (n, n) for n in names]
    return HEAD + "  " + foot + "\n" + "".join(("❯ " if i == sel else "  ") + r + "\n" for i, r in enumerate(rows))
ON_MAIN, ON_AGENT, ON_ONE = "↑/↓ to select", "enter to view · x to stop · ctrl+x ctrl+k to stop all agents", "enter to view · x to stop"
AT_PROMPT, ON_TASKS = MODES["bypass"] + " · ← 2 agents · ↓ to manage", "⏵⏵ bypass permissions on · 2 background tasks · enter to view tasks"
for foot, sel in ((ON_MAIN, 0), (ON_AGENT, 1), (ON_ONE, 2), (ON_TASKS, None)):
    check(mod.list_focus(panel(foot, sel)) is True, "the list has the keys: %r" % foot)
check(mod.list_focus(panel(AT_PROMPT, None)) is False, "the prompt has the keys")
check(mod.list_focus("● press enter to view · x to stop\n" + panel(AT_PROMPT, None)) is False, "a reply that quotes the hint")
check(mod.list_focus("") is False and mod.list_focus(None) is False, "nothing on screen")
for foot, sel in ((ON_MAIN, 0), (ON_AGENT, 1), (ON_ONE, 2)):
    body, typed, rows = mod.split_term("claude", panel(foot, sel).split("\n"))
    check(typed == "" and rows == ["Fable 5.2 │ proj ██ 83%"], "the list's hint is no status row: %r" % rows)
check(mod.list_rows(panel(ON_AGENT, 1)) == [("main", False), ("alpha", True), ("beta", False)], "rows: %r" % mod.list_rows(panel(ON_AGENT, 1)))
check(mod.list_rows(panel(AT_PROMPT, None)) == [("main", False), ("alpha", False), ("beta", False)], "rows, none chosen")
check(mod.list_rows(HEAD + "  " + AT_PROMPT + "\n") == [], "no list")

class Tui:
    """Claude's footer as a state machine: -1 the prompt, 0 the tasks row, 1 main, 2.. the agents."""
    def __init__(self, names, tasks=True):
        self.names, self.tasks, self.at, self.keys = list(names), tasks, -1, []
    def screen(self, t=None):
        if self.at == -1:
            return panel(AT_PROMPT, None, self.names)
        if self.at == 0:
            return panel(ON_TASKS, None, self.names)
        return panel(ON_MAIN if self.at == 1 else ON_AGENT, self.at - 1, self.names)
    def kitty(self, path, args, kitty=None, stdin=None, timeout=0):
        key = args[-1]
        self.keys.append(key)
        if key == "escape":
            self.at = -1
        elif key == "down":
            low = 0 if self.tasks else 1
            self.at = low if self.at == -1 else min(len(self.names) + 1, self.at + 1)
        elif key == "x" and self.at >= 2:
            del self.names[self.at - 2]
            self.at = 1
        return b""
mod.MODE_SETTLE = 0
def tui(names, at=-1, tasks=True):
    u = Tui(names, tasks)
    u.at = at
    mod._kitty, mod.read_screen = u.kitty, u.screen
    return u
u = tui(["alpha", "beta"])
check(mod.to_prompt(t) is True and u.keys == [], "the prompt already has the keys: nothing pressed: %r" % u.keys)
for at in (0, 1, 3):
    u = tui(["alpha", "beta"], at)
    check(mod.to_prompt(t) is True and u.keys == ["escape"] and u.at == -1, "Esc gives the keys back from %d: %r" % (at, u.keys))
u = tui(["alpha", "beta"])
u.kitty = lambda *a, **k: u.keys.append(a[1][-1]) or b""  # a Claude that ignores Esc
mod._kitty = u.kitty
u.at = 2
check(mod.to_prompt(t) is False and u.keys == ["escape", "escape"], "a list that keeps the keys is reported: %r" % u.keys)

u = tui(["alpha", "beta", "gamma"])
check(mod.stop_agent(t, "beta") is None, "beta is stopped")
check(u.names == ["alpha", "gamma"] and u.keys == ["down", "down", "down", "down", "x", "escape"] and u.at == -1, "walked to beta, x, back: %r %r" % (u.names, u.keys))
u = tui(["alpha", "beta"], at=3, tasks=False)  # the list had the keys, on another agent
check(mod.stop_agent(t, "alpha") is None and u.names == ["beta"] and u.at == -1, "from a list that had the keys: %r %r" % (u.names, u.keys))
u = tui(["alpha", "beta"])
check(mod.stop_agent(t, "omega") == "missing" and u.names == ["alpha", "beta"] and "x" not in u.keys and u.at == -1,
      "an agent that is not listed: nothing stopped, the keys back at the prompt: %r" % u.keys)
check(len(u.keys) < 12, "the walk ends at the bottom of the list: %r" % u.keys)
u = tui(["alpha", "beta"])
check(mod.stop_agent(t, "main") == "missing" and "x" not in u.keys, "main is never stopped")
mod.read_screen = lambda t: None
check(mod.stop_agent(t, "alpha") == "screen", "a screen that can not be read: nothing pressed")

if fails:
    print("\n".join(fails), file=sys.stderr)
    sys.exit(1)
PY
