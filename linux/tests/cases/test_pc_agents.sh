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

if fails:
    print("\n".join(fails), file=sys.stderr)
    sys.exit(1)
PY
