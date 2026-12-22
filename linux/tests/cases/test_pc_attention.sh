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
print("attention ok")
PY
echo "ok: pc attention"
