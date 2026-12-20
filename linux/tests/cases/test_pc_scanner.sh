#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The session scanner of vivac-pc-agents on its own, against a fake kitty (serves `@ ls` and
# `get-text --match` from files): sessions on every desktop, shells and other apps left out, at
# most 12 screens read per scan (rotating over the windows), at most 24 sessions, under 16 KB.
# No pad, no Hyprland, no network.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
bin="$repo_root/dotfiles/bridge/.local/bin"
fixtures="$repo_root/tests/fixtures/pc-agents"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-scanner.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin" "$sandbox/fk" "$sandbox/home"
cat >"$sandbox/bin/kitty-fake" <<'FAKE'
#!/usr/bin/env bash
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
*) exit 2 ;;
esac
FAKE
chmod +x "$sandbox/bin/kitty-fake"
export FK="$sandbox/fk" CALLS="$sandbox/calls"
: >"$CALLS"

python3 -I - "$sandbox" "$fixtures" "$bin" <<'PY'
import importlib.machinery, importlib.util, json, os, sys
sb, fx, bindir = sys.argv[1:4]
def fail(m): print("FAIL: " + m); sys.exit(1)
def fixture(name): return open("%s/%s.txt" % (fx, name), encoding="utf-8").read()
def put(path, body): open(path, "w", encoding="utf-8").write(body)
def calls(verb): return [c for c in open(sb + "/calls").read().splitlines() if (" %s " % verb) in c + " "]
loader = importlib.machinery.SourceFileLoader("agents", bindir + "/vivac-pc-agents")
spec = importlib.util.spec_from_loader("agents", loader)
agents = importlib.util.module_from_spec(spec); loader.exec_module(agents)
def win(i, fg, cwd="/work/user/proj"):
    return {"id": i, "title": "t%d" % i, "pid": 100 + i, "cwd": cwd, "cmdline": ["/bin/bash"],
            "foreground_processes": [{"pid": 200 + i, "cwd": cwd, "cmdline": fg}]}
def ls(pid, *wins): put("%s/fk/kitty-%d.ls" % (sb, pid), json.dumps([{"id": 1, "tabs": [{"id": 1, "windows": list(wins)}]}]))
CLAUDE = ["claude", "--permission-mode", "bypassPermissions"]
def client(addr, ws, pid, cls="kitty"): return {"address": addr, "mapped": True, "workspace": {"id": ws}, "class": cls, "pid": pid}
def scanner(): return agents.Scanner(sb + "/bin/kitty-fake", lambda pid: "%s/kitty-%d" % (sb, pid), home="/work/user")

# desktops outside any set, shells, other apps, special workspaces and unmapped windows
ls(7001, win(1, CLAUDE), win(2, ["/bin/bash"]))
ls(7003, win(1, ["codex"], "/work/user/other"))
ls(7005, win(1, CLAUDE))
for pid in (7001, 7003, 7005): put("%s/fk/kitty-%d.1.txt" % (sb, pid), fixture("claude-idle"))
rows = [client("0xa1", 1, 7001), client("0xa3", 3, 7003), client("0xa5", -98, 7005), client("0xa6", 4, 7006, "firefox"),
        dict(client("0xa7", 5, 7007), mapped=False)]
out = scanner().scan(rows)
if [(r["w"], r["ws"], r["agent"], r["dir"]) for r in out] != [("0xa1:1", 1, "claude", "~/proj"), ("0xa3:1", 3, "codex", "~/other")]:
    fail("sessions: %r" % [(r["w"], r["ws"], r["agent"], r["dir"]) for r in out])
if out[0]["state"] != "turn" or out[0]["title"] != "t1": fail("record: %r" % out[0])

# at most 12 screens per scan, at most 24 sessions, under 16 KB; the reads rotate
ls(7001, *[win(i, CLAUDE) for i in range(1, 31)])
for i in range(1, 31): put("%s/fk/kitty-7001.%d.txt" % (sb, i), fixture("claude-idle"))
open(sb + "/calls", "w").close()
sc = scanner()
rows = [client("0xa1", 11, 7001)]
out = sc.scan(rows)
if len(calls("get-text")) > 12: fail("%d windows read in one scan (max 12)" % len(calls("get-text")))
if len(out) > 24: fail("%d sessions (max 24)" % len(out))
if len(("n sess " + json.dumps({"s": out}, separators=(",", ":"))).encode()) > 16 * 1024: fail("sessions over 16 KB")
seen = set()
for _ in range(4): seen |= {x["w"] for x in sc.scan(rows) if x["state"]}
if len(seen) < 24: fail("the reads do not rotate over the windows: %d seen" % len(seen))
if len(calls("ls")) != 1: fail("`@ ls` ran %d times in a few scans (cached 5 s)" % len(calls("ls")))
print("scanner ok")
PY
echo "ok: pc scanner"
