#!/usr/bin/env bash
# The fakes are shell source written out literally: their $ expands when they run.
# shellcheck disable=SC2016
set -Eeuo pipefail

# Media from the phone to an agent's prompt (vivac-pc-pad + vivac-pc-agents), against a fake kitty and a fake
# hyprctl. Checks the wire: caps.media; `s u EXT N` + bytes stores a file the pad names itself (0700 folder, 0600
# file) and answers `up ok ID` or `up no WHY` without losing its place in the stream; `s a W ID,...` pastes each
# path with bracketed paste into W only, waits for Claude's image chip and presses Enter, or says why it did not.
# Nothing touches the live machine.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
bin="$repo_root/dotfiles/bridge/.local/bin"
tool="$bin/vivac-pc-pad"
fixtures="$repo_root/tests/data/pc-agents"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-media.XXXXXX")"
server=""
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null || true; rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
mkdir -p "$sandbox/bin" "$sandbox/run" "$sandbox/hypr" "$sandbox/fk" "$sandbox/userhome/proj" "$sandbox/data"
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
# kitty @ --to unix:SOCK VERB ...: logs argv (and stdin of send-text as base64), serves files from $FK. While
# $FK/chip exists, a bracketed paste of an image path shows on the window's screen as Claude's chip.
sock="${3#unix:}"
name="$(basename "$sock")"
printf 'kitty %s\n' "$*" >>"$CALLS"
all="$*"
id="${all##*--match id:}"
id="${id%% *}"
case "$4" in
ls)
	[[ -f "$FK/$name.ls" ]] || exit 1
	cat "$FK/$name.ls"
	;;
get-text)
	[[ -f "$FK/$name.$id.txt" ]] || exit 1
	cat "$FK/$name.$id.txt"
	;;
send-text)
	body="$(base64 -w0)"
	printf 'stdin %s\n' "$body" >>"$CALLS"
	if [[ "$all" == *--bracketed-paste* && -f "$FK/chip" && "$(printf %s "$body" | base64 -d)" == *.jpg\  ]]; then
		sed -i 's/^❯\(.*\)$/❯\1 [Image #7] /' "$FK/$name.$id.txt"
	fi
	;;
send-key | close-window) ;;
*) exit 2 ;;
esac
FAKE
printf '#!/usr/bin/env bash\n' | tee "$sandbox/bin/claude" "$sandbox/bin/codex" >/dev/null
chmod +x "$sandbox/bin"/*
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export HYPR_STATE="$sandbox/hypr" FK="$sandbox/fk" CALLS="$sandbox/calls" HOME="$sandbox/userhome"
export HYPRCTL="$sandbox/bin/hyprctl-fake" VIVAC_KITTY="$sandbox/bin/kitty-fake" ADB="$sandbox/bin/adb"
export XDG_RUNTIME_DIR="$sandbox/run" XDG_STATE_HOME="$sandbox/state" XDG_DATA_HOME="$sandbox/data" HYPRLAND_INSTANCE_SIGNATURE=fakesig
export VIVAC_PAD_PORT="$port" VIVAC_PAD_BIND=127.0.0.1 VIVAC_PAD_SINK="$sandbox/sink" VIVAC_PAD_WATCH=30
export PATH="$sandbox/bin:$PATH"
export VIVAC_PAD_SESS_EVERY=0.4 VIVAC_PAD_SESS_FAST=0.15 VIVAC_PAD_TEXT_EVERY=0.3
export VIVAC_PAD_MEDIA_CAP=65536 VIVAC_PAD_MEDIA_KEEP=100000 VIVAC_PAD_CHIP_WAIT=0.6
screen_port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
export VIVAC_SCREEN_PORT="$screen_port" VIVAC_SCREEN_BIND=127.0.0.1 VIVAC_PHONE_SCREEN=/bin/true
: >"$CALLS"
: >"$VIVAC_PAD_SINK"
tok="$("$tool" token)"
"$tool" serve 2>"$sandbox/serve.log" &
server=$!

server_log="$sandbox/serve.log"
python3 -I - "$port" "$tok" "$sandbox" "$fixtures" <<'PY' || { cat "$server_log" >&2; fail "media scenario failed (see above)"; }
import base64, glob, json, os, re, socket, stat, sys, time
port, token, sb, fx = int(sys.argv[1]), sys.argv[2], sys.argv[3], sys.argv[4]
home = sb + "/userhome"
media = sb + "/data/vivac/media"
def fail(m):
    print("FAIL: " + m); print("last calls: %r" % open(sb + "/calls").read().splitlines()[-6:]); sys.exit(1)
def fixture(name): return open("%s/%s.txt" % (fx, name), encoding="utf-8").read()
def put(path, body): open(path + ".tmp", "w", encoding="utf-8").write(body); os.replace(path + ".tmp", path)
def screen(pid, kid, body): put("%s/fk/kitty-%d.%d.txt" % (sb, pid, kid), body)
def calls(): return open(sb + "/calls").read().splitlines()
def reset(): open(sb + "/calls", "w").close()
def pastes():
    """(argv, text) of every send-text since the last reset, in order."""
    c = calls()
    return [(c[i], base64.b64decode(c[i + 1].split(" ", 1)[1]).decode()) for i in range(len(c) - 1) if " send-text " in c[i] and c[i + 1].startswith("stdin ")]
def keys(): return [c.rsplit(" ", 1)[1] for c in calls() if " send-key " in c]
def win(i, fg, cwd=None):
    cwd = cwd or home + "/proj"
    return {"id": i, "title": "t%d" % i, "pid": 100 + i, "cwd": cwd, "cmdline": ["/bin/bash"],
            "foreground_processes": [{"pid": 200 + i, "cwd": cwd, "cmdline": fg}]}
CLAUDE = ["claude"]
def ls(pid, *wins): put("%s/fk/kitty-%d.ls" % (sb, pid), json.dumps([{"id": 1, "tabs": [{"id": 1, "windows": list(wins)}]}]))
put(sb + "/hypr/clients.json", json.dumps([{"address": a, "mapped": True, "workspace": {"id": w, "name": str(w)},
    "class": "kitty", "title": "x", "pid": p} for a, w, p in (("0xa1", 11, 7001), ("0xa4", 1, 7004))]))
put(sb + "/hypr/monitors.json", json.dumps([{"name": "VIVAC-PHONE", "activeWorkspace": {"id": 13}}]))
put(sb + "/hypr/active.json", "{}")
socks = []
for pid in (7001, 7004):
    s = socket.socket(socket.AF_UNIX); s.bind("%s/run/kitty-%d" % (sb, pid)); socks.append(s)
ls(7001, win(1, CLAUDE), win(2, ["codex"])); ls(7004, win(1, ["/bin/bash"]))
screen(7001, 1, fixture("claude-idle")); screen(7001, 2, "codex\n› \n"); screen(7004, 1, "$ ")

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
            except OSError: return
            if not d: return
            self.buf += d
            while b"\n" in self.buf:
                h, _, self.buf = self.buf.partition(b"\n"); self.lines.append(h.decode())
    def wait_after(self, n0, pred, secs=4):
        end = time.time() + secs
        while time.time() < end:
            for l in self.lines[n0:]:
                if pred(l): return l
            self.pump(0.1)
        fail("timed out after line %d; got %r" % (n0, [l[:70] for l in self.lines[n0:]]))
    def upload(self, ext, data, n=None):
        """s u EXT N + bytes on this line; the answer line."""
        n0 = len(self.lines)
        self.f.write(("s u %s %d\n" % (ext, len(data) if n is None else n)).encode() + data)
        return self.wait_after(n0, lambda l: l.startswith("up "))
def jn(l): return json.loads(l.split(" ", 2)[2])

JPG = b"\xff\xd8\xff\xe0" + b"jpeg-bytes" * 300
MP4 = b"\x00\x00\x00\x18ftypmp42" + b"video" * 200
OGG = b"OggS" + b"audio" * 100

# 1. the capability is announced
a = Pad(); a.send("n on")
caps = jn(a.wait_after(0, lambda l: l.startswith("n caps ")))
if caps.get("media") != 1: fail("caps without media: %r" % caps)
if caps.get("files") != 1: fail("caps without files: %r" % caps)

# 2. an upload on its own short connection: the pad names the file, 0700 folder, 0600 file, nothing half-written left
u = Pad()
r = u.upload("jpg", JPG)
m = re.fullmatch(r"up ok ([0-9a-f]{16})", r)
if not m: fail("upload answer: %r" % r)
img = m.group(1); path = "%s/m-%s.jpg" % (media, img)
if open(path, "rb").read() != JPG: fail("the stored file differs")
if stat.S_IMODE(os.stat(path).st_mode) != 0o600 or stat.S_IMODE(os.stat(media).st_mode) != 0o700: fail("modes: file %o dir %o" % (os.stat(path).st_mode, os.stat(media).st_mode))
if glob.glob(media + "/*.part"): fail("a .part was left behind")
vid = re.fullmatch(r"up ok ([0-9a-f]{16})", u.upload("mp4", MP4)).group(1)
aud = re.fullmatch(r"up ok ([0-9a-f]{16})", u.upload("ogg", OGG)).group(1)
if not os.path.isfile("%s/m-%s.mp4" % (media, vid)) or not os.path.isfile("%s/m-%s.ogg" % (media, aud)): fail("video or audio not stored")
if len({img, vid, aud}) != 3: fail("ids repeat")
# any other file travels by its plain extension, stored as it is (caps.files): an XML, a PDF, a file with no known kind
doc = re.fullmatch(r"up ok ([0-9a-f]{16})", u.upload("xml", b"<?xml version='1.0'?><a/>")).group(1)
raw = re.fullmatch(r"up ok ([0-9a-f]{16})", u.upload("bin", b"MZ" + b"x" * 500)).group(1)
if open("%s/m-%s.xml" % (media, doc), "rb").read() != b"<?xml version='1.0'?><a/>": fail("the XML was not stored whole")
if stat.S_IMODE(os.stat("%s/m-%s.bin" % (media, raw)).st_mode) != 0o600: fail("a plain file is not 0600")

# 3. refusals answer and keep the stream in step: an extension that is no plain one, bytes that are not that kind
before = sorted(os.listdir(media))
for bad in ("XML", "tar.gz", "part", "abcdefghijk", "a_b", "é"):
    if u.upload(bad, JPG) != "up no type": fail("the extension %r was not refused" % bad)
if u.upload("jpg", b"MZ" + b"x" * 500) != "up no type": fail("bytes that are no JPEG were stored as one")
if u.upload("../x", JPG) != "up no type": fail("a path as extension was not refused")
u.send("p"); u.wait_after(0, lambda l: l == "pong")
if sorted(os.listdir(media)) != before: fail("a refused upload left a file: %r" % os.listdir(media))
# over the cap: told, and the line ends (its bytes can not be trusted or skipped)
if u.upload("mp4", b"", n=65537) != "up no size": fail("an upload over the cap was not refused by size")
u.send("p"); u.pump(0.5)
if u.lines.count("pong") != 1: fail("the line went on after an upload over the cap")
u = Pad(); u.send("s u jpg 0"); u.send("p"); u.pump(0.5)
if "pong" in u.lines: fail("a zero-length upload must end the line")
# a body that stops halfway leaves nothing
u = Pad(); u.f.write(b"s u jpg 5000\n" + JPG[:100]); u.s.close(); time.sleep(0.5)
if sorted(os.listdir(media)) != before: fail("a broken upload left a file: %r" % os.listdir(media))

# 4. s a W IDS: each path pasted with bracketed paste into W only, in order, then Enter once Claude shows its chip
reset(); open(sb + "/fk/chip", "w").close()
n0 = len(a.lines); a.send("s a 0xa1:1 %s,%s" % (img, vid))
att = jn(a.wait_after(n0, lambda l: l.startswith("n att ")))
if att != {"w": "0xa1:1", "ok": 1}: fail("att answer: %r" % att)
got = pastes()
if [t for _, t in got] != ["%s/m-%s.jpg " % (media, img), "%s/m-%s.mp4 " % (media, vid)]: fail("pasted: %r" % got)
if not all("--bracketed-paste enable" in c and "--match id:1 " in c + " " and "kitty-7001" in c for c, _ in got): fail("paste argv: %r" % [c for c, _ in got])
if keys() != ["enter"]: fail("keys after the paste: %r" % keys())
if calls().index(next(c for c in calls() if " send-key " in c)) < max(i for i, c in enumerate(calls()) if " send-text " in c): fail("Enter went before the last paste")
screen(7001, 1, fixture("claude-idle"))

# 5. no chip on Claude's screen: the image did not attach, so no Enter, and the phone is told
os.remove(sb + "/fk/chip"); reset()
n0 = len(a.lines); a.send("s a 0xa1:1 %s" % img)
att = jn(a.wait_after(n0, lambda l: l.startswith("n att ")))
if att != {"w": "0xa1:1", "ok": 0, "why": "paste"}: fail("att without chip: %r" % att)
if keys(): fail("Enter was pressed although the image did not attach")
# a video or an audio has no chip to wait for
reset(); n0 = len(a.lines); a.send("s a 0xa1:1 %s" % aud)
if jn(a.wait_after(n0, lambda l: l.startswith("n att "))) != {"w": "0xa1:1", "ok": 1} or keys() != ["enter"]: fail("an audio alone was not sent")
# so does any other file: its path, as stored
reset(); n0 = len(a.lines); a.send("s a 0xa1:1 %s" % doc)
if jn(a.wait_after(n0, lambda l: l.startswith("n att "))) != {"w": "0xa1:1", "ok": 1} or keys() != ["enter"]: fail("an XML alone was not sent")
if [t for _, t in pastes()] != ["%s/m-%s.xml " % (media, doc)]: fail("pasted for the XML: %r" % pastes())
# codex takes the paste as it is
reset(); n0 = len(a.lines); a.send("s a 0xa1:2 %s" % img)
if jn(a.wait_after(n0, lambda l: l.startswith("n att "))) != {"w": "0xa1:2", "ok": 1} or keys() != ["enter"]: fail("codex was not sent the image")

# 6. an id the pad does not hold, a window that runs no agent: nothing is typed
reset(); n0 = len(a.lines); a.send("s a 0xa1:1 %s,%s" % (img, "0" * 16))
if jn(a.wait_after(n0, lambda l: l.startswith("n att "))) != {"w": "0xa1:1", "ok": 0, "why": "missing"}: fail("a missing id was not refused whole")
n0 = len(a.lines); a.send("s a 0xa4:1 %s" % img)
if jn(a.wait_after(n0, lambda l: l.startswith("n att "))) != {"w": "0xa4:1", "ok": 0, "why": "gone"}: fail("a shell took an attachment")
a.pump(0.3)
if pastes() or keys(): fail("something was typed for a refused s a: %r" % calls())
# malformed lines are ignored and the line goes on
for bad in ("s a 0xa1:1", "s a 0xa1:1 ../../etc/passwd", "s a 0xa1:1 " + ",".join([img] * 9), "s a nope " + img, "s a 0xa1:1 %s," % img):
    a.send(bad)
n0 = len(a.lines); a.send("p"); a.wait_after(n0, lambda l: l == "pong"); a.pump(0.3)
if pastes() or keys() or [l for l in a.lines[n0:] if l.startswith("n att ")]: fail("a malformed s a did something: %r" % calls())

# 7. cleanup before each upload: files past a week, stale parts, and the oldest ones over the folder's size
old = "%s/m-%s.jpg" % (media, "a" * 16); open(old, "wb").write(JPG); os.utime(old, (time.time() - 8 * 86400,) * 2)
part = media + "/x.part"; open(part, "wb").write(b"half"); os.utime(part, (time.time() - 7200,) * 2)
alien = media + "/notes.txt"; open(alien, "w").write("not ours")
u = Pad(); u.upload("jpg", JPG)
if os.path.exists(old) or os.path.exists(part): fail("old files were not cleaned")
if not os.path.exists(alien) or not os.path.exists(path): fail("cleanup removed what it should keep")
for i in range(40): u.upload("mp4", MP4 + bytes([i]) * 4000)
total = sum(os.path.getsize(p) for p in glob.glob(media + "/m-*"))
if total > 100000: fail("the folder grew past its size: %d" % total)
if os.path.exists(path): fail("the oldest file outlived the size cap")

# 7b. s x W closes that one kitty window, an agent's or a terminal the phone was told of; anything after W is refused
if caps.get("close") != 1: fail("caps without close: %r" % caps)
reset(); a.send("s x 0xa1:2"); a.send("s x 0xa4:1"); a.send("s x 0xa1:1 now"); a.send("s x nope")
n0 = len(a.lines); a.send("p"); a.wait_after(n0, lambda l: l == "pong"); time.sleep(0.8)
shut = [c for c in calls() if " close-window " in c]
if len(shut) != 2 or "kitty-7001" not in shut[0] or not shut[0].endswith("--match id:2"): fail("close-window calls: %r" % shut)
if "kitty-7004" not in shut[1] or not shut[1].endswith("--match id:1"): fail("closing a terminal: %r" % shut)

# 8. the link off: no upload is stored, no attachment is typed
reset(); n = len(os.listdir(media))
a.send("L off"); time.sleep(0.4)
u = Pad()
if u.upload("jpg", JPG) != "up no off": fail("an upload was taken with the link off")
if len(os.listdir(media)) != n: fail("a file was stored with the link off")
print("ok")
PY
printf 'ok\n'
