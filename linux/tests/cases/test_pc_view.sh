#!/usr/bin/env bash
set -Eeuo pipefail

# vivac-pc-view: the file a viewer window (eog, mpv, xpdf...) was started with from a terminal, found through a
# fake /proc, kept on a shelf under an id nobody can guess, and handed to the phone over HTTP with byte ranges.
# Nothing touches the live machine.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-pc-view"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-view.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
[[ -f "$tool" ]] || fail "vivac-pc-view is missing"

python3 -I - "$tool" "$sandbox" <<'PY' || fail "view scenario failed (see above)"
import importlib.machinery, importlib.util, os, socket, sys, threading
tool, sb = sys.argv[1], sys.argv[2]
loader = importlib.machinery.SourceFileLoader("vivac_pc_view", tool)
spec = importlib.util.spec_from_loader("vivac_pc_view", loader)
V = importlib.util.module_from_spec(spec)
loader.exec_module(V)
def fail(m):
    print("FAIL: " + m); sys.exit(1)

# 1. what a name is: a closed list of endings, whatever their case
for name, kind in (("a.JPG", "image"), ("b.png", "image"), ("c.webp", "image"), ("d.mp4", "video"), ("e.mkv", "video"),
                   ("f.mp3", "audio"), ("g.flac", "audio"), ("h.pdf", "pdf"), ("i.txt", None), ("j", None), ("k.pdf.sh", None)):
    if V.kind_of(name) != kind: fail("kind_of(%r) = %r" % (name, V.kind_of(name)))
if V.mime_of("d.mp4") != "video/mp4" or V.mime_of("h.pdf") != "application/pdf" or V.mime_of("a.JPG") != "image/jpeg": fail("mime_of")

# 2. a fake /proc: kitty 100 -> bash 110 -> mpv 120 (and a wrapper 130 -> eog 131); 200 is another kitty with xpdf 210
proc, home = sb + "/proc", sb + "/home"
os.makedirs(home + "/films"); os.makedirs(home + "/docs")
for name in ("films/one film.mkv", "films/pic.png", "docs/paper.pdf", "docs/notes.txt"):
    open(os.path.join(home, name), "wb").write(b"0123456789")
def task(pid, ppid, cwd, *argv):
    d = "%s/%d" % (proc, pid); os.makedirs(d)
    open(d + "/stat", "w").write("%d (some (odd) name) S %d 1 1 0\n" % (pid, ppid))
    open(d + "/cmdline", "wb").write(b"".join(a.encode() + b"\0" for a in argv))
    os.symlink(cwd, d + "/cwd")
task(100, 1, home, "kitty"); task(110, 100, home, "bash")
task(120, 110, home + "/films", "mpv", "--fs", "--volume=40", "one film.mkv")
task(130, 110, home, "sh", "-c", "eog"); task(131, 130, home, "eog", home + "/films/pic.png")
task(140, 110, home + "/docs", "eog", "notes.txt")          # not something the phone shows
task(150, 110, home, "mpv", "--", "films/gone.mkv")         # a file that is not there
task(160, 110, home, "mpv", "https://example.org/x.mp4")    # not a file at all
task(200, 1, home, "kitty"); task(210, 200, home + "/docs", "xpdf", "paper.pdf")
if V.ancestors(131, proc) != [130, 110, 100, 1]: fail("ancestors: %r" % V.ancestors(131, proc))
if V.ancestors(999, proc) != []: fail("ancestors of nobody")
if V.file_of(120, proc) != home + "/films/one film.mkv": fail("file_of a relative name with a space: %r" % V.file_of(120, proc))
if V.file_of(131, proc) != home + "/films/pic.png": fail("file_of an absolute name")
for pid in (140, 150, 160, 999):
    if V.file_of(pid, proc) is not None: fail("file_of(%d) found %r" % (pid, V.file_of(pid, proc)))

# 3. the viewer windows that come from one terminal: by class (closed list) and by descent
def cl(addr, cls, pid, ws=3): return {"address": addr, "class": cls, "pid": pid, "mapped": True, "workspace": {"id": ws}}
clients = [cl("0xa1", "kitty", 100), cl("0xb1", "mpv", 120), cl("0xb2", "Eog", 131), cl("0xb3", "eog", 140), cl("0xb4", "mpv", 150),
           cl("0xb5", "firefox", 120), cl("0xc1", "kitty", 200), cl("0xc2", "xpdf", 210), {"address": "junk"}, "junk"]
got = V.find(clients, 100, proc)
want = [{"a": "0xb1", "path": home + "/films/one film.mkv", "kind": "video", "name": "one film.mkv"},
        {"a": "0xb2", "path": home + "/films/pic.png", "kind": "image", "name": "pic.png"}]
if got != want: fail("find from kitty 100: %r" % got)
if [f["a"] for f in V.find(clients, 200, proc)] != ["0xc2"]: fail("find from kitty 200")
if V.find(clients, 999, proc) or V.find(None, 100, proc) or V.find(clients, None, proc): fail("find from nobody")

# 4. the shelf: an id per file that nobody can guess, the same one while it is the same file, gone when it is old
now = [1000.0]
shelf = V.Shelf(ttl=60, cap=3, clock=lambda: now[0])
a = shelf.put(home + "/films/pic.png"); b = shelf.put(home + "/films/one film.mkv")
if a == b or shelf.put(home + "/films/pic.png") != a: fail("ids: %r %r" % (a, b))
import re
if not re.fullmatch(r"[A-Za-z0-9_-]{22,}", a): fail("id shape: %r" % a)
if shelf.get(a) != home + "/films/pic.png" or shelf.get("nope") is not None or shelf.get("") is not None: fail("get")
# once its showing is over (retire), the file gets another id the next time, and the old one still answers
r = shelf.put(home + "/docs/paper.pdf"); shelf.retire(r); shelf.retire("nope"); r2 = shelf.put(home + "/docs/paper.pdf")
if r2 == r or shelf.get(r) != home + "/docs/paper.pdf" or shelf.get(r2) != home + "/docs/paper.pdf" or shelf.put(home + "/docs/paper.pdf") != r2: fail("retire")
shelf = V.Shelf(ttl=60, cap=3, clock=lambda: now[0]); a = shelf.put(home + "/films/pic.png"); b = shelf.put(home + "/films/one film.mkv")
if shelf.put(home + "/docs/notes.txt") is not None or shelf.put(home + "/films/gone.mkv") is not None: fail("the shelf took what the phone can not show")
now[0] += 61
if shelf.get(a) is not None: fail("an old id still answers")
c = shelf.put(home + "/films/pic.png")
if c == a: fail("an id came back after it expired")
ids = [shelf.put(p) for p in (home + "/films/one film.mkv", home + "/docs/paper.pdf")]
os.link(home + "/films/pic.png", home + "/films/pic2.png")
d = shelf.put(home + "/films/pic2.png")
if shelf.get(c) is not None or shelf.get(d) is None or len([i for i in ids if shelf.get(i)]) != 2: fail("the cap drops the oldest")

# 5. HTTP: GET and HEAD of /m/ID, whole or a range; everything else is not ours or is refused
def ask(method, path, headers=None, off=False):
    x, y = socket.socketpair()
    out = {}
    def run(): out["mine"] = V.serve(y, method, path, headers or {}, shelf, lambda: off); y.close()
    t = threading.Thread(target=run); t.start()
    data = b""
    while True:
        chunk = x.recv(65536)
        if not chunk: break
        data += chunk
    t.join(); x.close()
    head, _, body = data.partition(b"\r\n\r\n")
    lines = head.decode().split("\r\n")
    return out["mine"], lines[0] if data else "", {k.lower(): v for k, _, v in (l.partition(": ") for l in lines[1:])}, body
pdf = ids[1]
mine, status, h, body = ask("GET", "/m/" + pdf)
if not mine or status != "HTTP/1.1 200 OK" or body != b"0123456789": fail("GET whole: %r %r %r" % (mine, status, body))
if h.get("content-type") != "application/pdf" or h.get("content-length") != "10" or h.get("accept-ranges") != "bytes": fail("GET headers: %r" % h)
if "no-store" not in h.get("cache-control", ""): fail("the file may be kept by a cache: %r" % h)
for rng, want_body, want_range in (("bytes=2-5", b"2345", "bytes 2-5/10"), ("bytes=7-", b"789", "bytes 7-9/10"),
                                   ("bytes=-3", b"789", "bytes 7-9/10"), ("bytes=0-99", b"0123456789", "bytes 0-9/10")):
    mine, status, h, body = ask("GET", "/m/" + pdf, {"range": rng})
    if status != "HTTP/1.1 206 Partial Content" or body != want_body or h.get("content-range") != want_range or h.get("content-length") != str(len(want_body)):
        fail("range %s: %r %r %r" % (rng, status, h, body))
for rng in ("bytes=10-", "bytes=5-2", "bytes=x-y", "lines=1-2", "bytes=1-2,4-5"):
    mine, status, h, body = ask("GET", "/m/" + pdf, {"range": rng})
    if status != "HTTP/1.1 416 Range Not Satisfiable" or body or h.get("content-range") != "bytes */10": fail("bad range %s: %r %r" % (rng, status, h))
mine, status, h, body = ask("HEAD", "/m/" + pdf)
if status != "HTTP/1.1 200 OK" or body or h.get("content-length") != "10": fail("HEAD: %r %r %r" % (status, h, body))
for method, path, want in (("GET", "/m/nope", "404"), ("GET", "/m/", "404"), ("GET", "/m/%s/x" % pdf, "404"), ("GET", "/m/../etc/passwd", "404"),
                           ("POST", "/m/" + pdf, "405"), ("GET", "/m/" + a, "404")):
    mine, status, h, body = ask(method, path)
    if not mine or want not in status or body: fail("%s %s: %r %r" % (method, path, status, body))
mine, status, h, body = ask("GET", "/m/" + pdf, off=True)
if not mine or "404" not in status or body: fail("with the link off a file still left: %r" % status)
for path in ("/", "/ws", "/media", "/f/x.ttf"):
    mine, status, h, body = ask("GET", path)
    if mine or status: fail("%s is not this module's, but it answered: %r %r" % (path, mine, status))
# 5b. the folder of a file on the shelf: its list (/m/ID/ls) and each of its files by name (/m/ID/f/NAME), so the
# phone goes through the photos and films beside the one it was handed; never a path, never another kind
import json
film = ids[0]
for name in ("films/Zeta.JPG", "films/song.mp3", "films/notes.txt", "films/b.pdf"):
    open(os.path.join(home, name), "wb").write(b"abc")
os.makedirs(home + "/films/dir.png"); os.symlink(home + "/films/nowhere.png", home + "/films/dangling.png")
mine, status, h, body = ask("GET", "/m/%s/ls" % film)
if not mine or status != "HTTP/1.1 200 OK" or h.get("content-type") != "application/json" or "no-store" not in h.get("cache-control", ""): fail("ls: %r %r" % (status, h))
want = {"i": 0, "f": [{"n": "one film.mkv", "k": "video"}, {"n": "pic.png", "k": "image"}, {"n": "pic2.png", "k": "image"}, {"n": "song.mp3", "k": "audio"}, {"n": "Zeta.JPG", "k": "image"}]}
if json.loads(body) != want or h.get("content-length") != str(len(body)): fail("ls body: %r" % body)
if home.encode() in body: fail("the list gives the folder away")
mine, status, h, body = ask("HEAD", "/m/%s/ls" % film)
if status != "HTTP/1.1 200 OK" or body: fail("HEAD ls: %r %r" % (status, body))
V.LIST_CAP = 2  # a folder with more than the list holds: the files around the one shown
mine, status, h, body = ask("GET", "/m/%s/ls" % d)
if json.loads(body) != {"i": 1, "f": want["f"][1:3]}: fail("ls of a long folder: %r" % body)
V.LIST_CAP = 2000
mine, status, h, body = ask("GET", "/m/%s/f/Zeta.JPG" % film)
if status != "HTTP/1.1 200 OK" or body != b"abc" or h.get("content-type") != "image/jpeg": fail("a file beside: %r %r %r" % (status, h, body))
mine, status, h, body = ask("GET", "/m/%s/f/one%%20film.mkv" % d, {"range": "bytes=2-5"})
if status != "HTTP/1.1 206 Partial Content" or body != b"2345" or h.get("content-type") != "video/x-matroska": fail("a film beside, by range: %r %r" % (status, body))
for path in ("/m/%s/f/notes.txt" % film, "/m/%s/f/b.pdf" % film, "/m/%s/f/nope.png" % film, "/m/%s/f/dir.png" % film, "/m/%s/f/dangling.png" % film,
             "/m/%s/f/..%%2Fdocs%%2Fpic.png" % film, "/m/%s/f/%%2e%%2e" % film, "/m/%s/f/" % film, "/m/%s/f/a/pic.png" % film, "/m/%s/f/pic.png%%00.txt" % film,
             "/m/%s/ls/" % film, "/m/%s/ls" % pdf, "/m/%s/f/paper.pdf" % pdf, "/m/%s/ls" % ("A" * 22)):
    mine, status, h, body = ask("GET", path)
    if not mine or "404" not in status or body: fail("%s: %r %r" % (path, status, body))
mine, status, h, body = ask("GET", "/m/%s/ls" % film, off=True)
if "404" not in status or body: fail("with the link off a list still left: %r" % status)
mine, status, h, body = ask("POST", "/m/%s/ls" % film)
if "405" not in status: fail("POST ls: %r" % status)
# a file that went away after it was shelved
os.remove(home + "/docs/paper.pdf")
mine, status, h, body = ask("GET", "/m/" + pdf)
if "404" not in status: fail("a file that is gone: %r" % status)

# 6. the browser viewer's port asks whoever serves it first (handle's extra), so /m/ID is answered there
loader = importlib.machinery.SourceFileLoader("vivac_pc_browser", os.path.join(os.path.dirname(tool), "vivac-pc-browser"))
spec = importlib.util.spec_from_loader("vivac_pc_browser", loader)
B = importlib.util.module_from_spec(spec)
loader.exec_module(B)
def port(request, extra):
    x, y = socket.socketpair()
    t = threading.Thread(target=B.handle, args=(y, "tok", lambda: False, extra)); t.start()
    x.sendall(request.encode()); data = b""
    while True:
        chunk = x.recv(65536)
        if not chunk: break
        data += chunk
    t.join(); x.close()
    return data.split(b"\r\n")[0].decode(), data.partition(b"\r\n\r\n")[2]
files = lambda conn, method, path, headers: V.serve(conn, method, path, headers, shelf)
live = shelf.put(home + "/films/pic.png")
if port("GET /m/%s HTTP/1.1\r\nRange: bytes=1-3\r\n\r\n" % live, files) != ("HTTP/1.1 206 Partial Content", b"123"): fail("a file through the viewer's port")
if port("HEAD /m/%s HTTP/1.1\r\n\r\n" % live, files)[0] != "HTTP/1.1 200 OK": fail("HEAD through the viewer's port")
if "404" not in port("GET /m/%s HTTP/1.1\r\n\r\n" % live, None)[0]: fail("without the pad's files, /m/ should be nobody's")
status, body = port("GET / HTTP/1.1\r\n\r\n", files)
if status != "HTTP/1.1 200 OK" or b"<html" not in body.lower(): fail("the viewer page lost behind the files: %r" % status)
if "405" not in port("POST / HTTP/1.1\r\n\r\n", files)[0]: fail("POST to the page")
print("view ok")
PY
echo "ok: pc view"
