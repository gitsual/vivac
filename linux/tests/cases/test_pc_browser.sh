#!/usr/bin/env bash
set -Eeuo pipefail

# The computer's browser on the phone (vivac-pc-browser), against a fake Chromium that speaks just enough of the
# DevTools protocol. Checks the page it serves (no secret in it), the token, and the wire: frames, taps and the
# wheel mapped to the page's own size, typed text and keys, where an address may lead, history, the phone view
# and back, changing tab, the link switch and a Chromium that is not there. Nothing touches the live machine.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/dotfiles/bridge/.local/bin/vivac-pc-browser"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-pc-browser.XXXXXX")"
pids=()
trap 'for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done; rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}
[[ -f "$tool" ]] || fail "vivac-pc-browser is missing"

free_port() { python3 -c 'import socket; s = socket.socket(); s.bind(("127.0.0.1", 0)); print(s.getsockname()[1])'; }
cdp_port="$(free_port)"
web_port="$(free_port)"
dead_port="$(free_port)"
dead_web="$(free_port)"
printf 'sekret-token\n' >"$sandbox/token"

cat >"$sandbox/fake_chromium.py" <<'FAKE'
"""A Chromium that only answers /json/* and a page socket: every call is logged as "TAB METHOD {params}".
It has the real one's defect: once a picture was enlarged, dropping the phone's metrics leaves the page at the
enlarged size, until it is told its visible size."""
import base64, importlib.machinery, importlib.util, json, socket, sys, threading

tool, port, calls = sys.argv[1], int(sys.argv[2]), sys.argv[3]
loader = importlib.machinery.SourceFileLoader("vivac_pc_browser", tool)
spec = importlib.util.spec_from_loader("vivac_pc_browser", loader)
B = importlib.util.module_from_spec(spec)
loader.exec_module(B)
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36"
TABS = [
    {"id": "T1", "type": "page", "title": "Celebration - YouTube", "url": "https://www.youtube.com/watch?v=1"},
    {"id": "T2", "type": "page", "title": "Toledo", "url": "https://es.wikipedia.org/wiki/Toledo"},
    {"id": "S1", "type": "service_worker", "title": "worker", "url": "chrome-extension://x/y.js"},
    {"id": "D1", "type": "page", "title": "DevTools", "url": "devtools://devtools/bundled/inspector.html"},
]
lock = threading.Lock()


def log(line):
    with lock, open(calls, "a") as f:
        f.write(line + "\n")


def page(ws, tab):
    state = {"n": 0, "size": (1000, 500), "stuck": None}
    bar = 15 if tab == "T2" else 0  # T2's page scrolls: the window gives it 15 pixels more than the page counts
    while True:
        op, data = ws.recv()
        if op is None:
            return
        m = json.loads(data)
        method, p = m["method"], m.get("params", {})
        log("%s %s %s" % (tab, method, json.dumps(p, sort_keys=True)))
        r = {}
        if method.startswith("Input.") or method.startswith("Page.navigate") or method == "Page.reload":
            state["n"] += 1
        if method == "Page.captureScreenshot" and "clip" in p:
            state["stuck"] = (round(p["clip"]["width"] * p["clip"]["scale"]), round(p["clip"]["height"] * p["clip"]["scale"]))
        if method == "Page.captureScreenshot":
            r = {"data": base64.b64encode(b"\xff\xd8 %s frame %d" % (tab.encode(), state["n"])).decode()}
        elif method == "Page.getLayoutMetrics":
            r = {"cssVisualViewport": {"clientWidth": state["size"][0], "clientHeight": state["size"][1], "pageX": 0, "pageY": 120}}
        elif method == "Emulation.setDeviceMetricsOverride":
            # T2's page asks for a viewport 1120 wide, as Wikipedia's does: a phone's viewport rules give it that
            fixed = tab == "T2" and p.get("mobile")
            # and outside those rules the computer's scroll bars take their 15 pixels, unless hidden beforehand
            bars = 0 if p.get("mobile") or state.get("nobars") else 15
            state["size"] = (1120, round(p["height"] * 1120 / p["width"])) if fixed else (p["width"] - bars, p["height"] - bars)
        elif method == "Emulation.setScrollbarsHidden":
            state["nobars"] = p["hidden"]
        elif method == "Emulation.clearDeviceMetricsOverride":
            state["size"] = state["stuck"] or (1000, 500)
        elif method == "Emulation.setVisibleSize":
            state["size"], state["stuck"] = (p["width"] - bar, p["height"]), None
        elif method == "Runtime.evaluate" and "innerWidth" in p["expression"]:
            # T2's window is on a screen of density 2: a picture of it has two pixels for each of the page's
            r = {"result": {"type": "object", "value": [state["size"][0] + bar, state["size"][1], 2 if tab == "T2" else 1]}}
        elif method == "Browser.getWindowForTarget":
            r = {"windowId": 1, "bounds": {"width": 1100, "height": 600}}
        elif method == "Page.getNavigationHistory":
            r = {"currentIndex": 1, "entries": [{"id": 7, "url": "https://a.example/", "title": "A"},
                                                {"id": 8, "url": "https://www.youtube.com/watch?v=1", "title": "Celebration - YouTube"}]}
        ws.send_text(json.dumps({"id": m["id"], "result": r}))


def one(conn):
    try:
        req = B.read_request(conn)
        if not req:
            return
        method, path, headers = req
        if headers.get("upgrade", "").lower() == "websocket":
            ws = B.ws_accept(conn, headers)
            page(ws, path.rsplit("/", 1)[1])
            return
        body = None
        if path == "/json/list":
            body = [dict(t, webSocketDebuggerUrl="ws://127.0.0.1:%d/devtools/page/%s" % (port, t["id"])) for t in TABS]
        elif path == "/json/version":
            body = {"User-Agent": UA}
        elif path.startswith("/json/activate/"):
            log("activate " + path.rsplit("/", 1)[1])
            body = "ok"
        elif path.startswith("/json/new?"):
            log("new %s %s" % (method, path.split("?", 1)[1]))
            if method == "PUT":
                body = {"id": "N%d" % (1 + sum(t["id"].startswith("N") for t in TABS)), "type": "page", "title": "", "url": path.split("?", 1)[1]}
                TABS.append(body)
        elif path.startswith("/json/close/"):
            tid = path.rsplit("/", 1)[1]
            log("close " + tid)
            TABS[:] = [t for t in TABS if t["id"] != tid]
            body = "ok"
        data = json.dumps(body).encode()
        conn.sendall(b"HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(data) + data)
    except (OSError, ValueError):
        pass
    finally:
        conn.close()


srv = socket.socket()
srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
srv.bind(("127.0.0.1", port))
srv.listen(8)
while True:
    c, _ = srv.accept()
    threading.Thread(target=one, args=(c,), daemon=True).start()
FAKE

: >"$sandbox/calls"
python3 "$sandbox/fake_chromium.py" "$tool" "$cdp_port" "$sandbox/calls" &
pids+=($!)
env VIVAC_WEB_BIND=127.0.0.1 VIVAC_WEB_PORT="$web_port" VIVAC_WEB_CDP="127.0.0.1:$cdp_port" \
	VIVAC_WEB_TOKEN_FILE="$sandbox/token" VIVAC_WEB_OFF="$sandbox/link-off" VIVAC_WEB_HOT=0.02 VIVAC_WEB_IDLE=0.05 \
	python3 "$tool" serve 2>"$sandbox/serve.log" &
pids+=($!)
env VIVAC_WEB_BIND=127.0.0.1 VIVAC_WEB_PORT="$dead_web" VIVAC_WEB_CDP="127.0.0.1:$dead_port" \
	VIVAC_WEB_TOKEN_FILE="$sandbox/token" VIVAC_WEB_OFF="$sandbox/link-off" python3 "$tool" serve 2>>"$sandbox/serve.log" &
pids+=($!)

cat >"$sandbox/check.py" <<'CHECK'
import importlib.machinery, importlib.util, json, os, socket, sys, time, urllib.error, urllib.request

tool, web, dead_web, calls, off = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), sys.argv[4], sys.argv[5]
loader = importlib.machinery.SourceFileLoader("vivac_pc_browser", tool)
spec = importlib.util.spec_from_loader("vivac_pc_browser", loader)
B = importlib.util.module_from_spec(spec)
loader.exec_module(B)


def fail(msg):
    print(msg, file=sys.stderr)
    sys.exit(1)


def wait_port(port):
    for _ in range(100):
        try:
            socket.create_connection(("127.0.0.1", port), 0.2).close()
            return
        except OSError:
            time.sleep(0.05)
    fail("nothing listens on %d" % port)


def log():
    return open(calls).read().splitlines()


def logged(prefix, **want):
    """The params of the last logged call that starts with prefix and carries want."""
    for line in reversed(log()):
        if line.startswith(prefix + " "):
            p = json.loads(line[len(prefix) + 1:])
            if all(p.get(k) == v for k, v in want.items()):
                return p
    return None


def until(what, f, secs=3):
    end = time.time() + secs
    while time.time() < end:
        got = f()
        if got:
            return got
        time.sleep(0.02)
    fail("never happened: %s\n%s" % (what, "\n".join(log()[-12:])))


class Phone:
    def __init__(self, port, token="sekret-token", tab="", hello=True, extra=None):
        self.ws = B.ws_dial("127.0.0.1", port, "/ws")
        self.ws.sock.settimeout(3)
        self.msgs, self.frames = [], []
        if hello:
            self.say(**dict({"t": "hello", "token": token, "tab": tab, "w": 412, "h": 800, "dpr": 2.625}, **(extra or {})))

    def say(self, **m):
        self.ws.send_text(json.dumps(m))

    def pump(self):
        try:
            op, data = self.ws.recv()
        except (OSError, EOFError):
            return False
        if op is None:
            return False
        if op == 2:
            self.frames.append(data)
        else:
            self.msgs.append(json.loads(data))
        return True

    def got(self, t, **want):
        """Reads until a message of type t carrying want has arrived; the newest such."""
        end = time.time() + 3
        while time.time() < end:
            for m in reversed(self.msgs):
                if m.get("t") == t and all(m.get(k) == v for k, v in want.items()):
                    return m
            if not self.pump():
                break
        fail("no %s %s in %s" % (t, want, self.msgs))

    def frame(self, has):
        end = time.time() + 3
        while time.time() < end:
            if any(has in f for f in self.frames):
                return
            if not self.pump():
                break
        fail("no frame with %r in %r" % (has, self.frames[-3:]))

    def closed(self):
        end = time.time() + 3
        while time.time() < end:
            if not self.pump():
                return True
        return False


wait_port(web)
wait_port(dead_web)

# the page: served to anyone, so it holds no secret; nothing else is served
r = urllib.request.urlopen("http://127.0.0.1:%d/" % web)
html = r.read().decode()
if r.status != 200 or "text/html" not in r.headers["Content-Type"] or "<canvas" not in html:
    fail("the viewer page is not served")
if not all(x in html for x in ('id="mob"', 'id="tab"', 'id="desk"', ">Tablet<")):
    fail("the page does not offer the three views")
if "Nueva pestaña" not in html or "Cerrar pestaña" not in html:
    fail("the page cannot open or close tabs")
if "sekret-token" in html:
    fail("the page carries the token")
if "no-store" not in r.headers.get("Cache-Control", ""):
    fail("the page may be cached")
try:
    urllib.request.urlopen("http://127.0.0.1:%d/etc/passwd" % web)
    fail("an unknown path was served")
except urllib.error.HTTPError as e:
    if e.code != 404:
        fail("unknown path: %d" % e.code)

# a wrong token is told no and dropped, and Chromium is never asked anything
bad = Phone(web, token="nope")
bad.got("no")
if not bad.closed():
    fail("a wrong token keeps its socket")
silent = Phone(web, hello=False)
silent.say(t="tap", x=0.5, y=0.5)
if not silent.closed():
    fail("a socket that never said hello stays open")
if log():
    fail("Chromium was asked before a good hello: %s" % log())

# hello: the tabs (pages only, never DevTools' own), the page's size, where it is, and a picture
p = Phone(web)
tabs = p.got("tabs")
if [t["id"] for t in tabs["tabs"]] != ["T1", "T2"] or tabs["cur"] != "T1":
    fail("tabs: %s" % tabs)
if tabs["tabs"][0]["title"] != "Celebration - YouTube" or tabs["tabs"][1]["host"] != "es.wikipedia.org":
    fail("tab fields: %s" % tabs)
p.got("view", m="desk", w=1000, h=500)
nav = p.got("nav")
if (nav["url"], nav["title"], nav["back"], nav["fwd"]) != ("https://www.youtube.com/watch?v=1", "Celebration - YouTube", True, False):
    fail("nav: %s" % nav)
p.frame(b"T1 frame 0")
if not p.frames[0].startswith(b"\xff\xd8"):
    fail("the frame is not the JPEG itself")
shot = logged("T1 Page.captureScreenshot")
if shot.get("format") != "jpeg":
    fail("screenshot params: %s" % shot)

# an unchanged page sends its picture once
time.sleep(0.3)
while p.ws.sock.settimeout(0.1) or p.pump():
    pass
p.ws.sock.settimeout(3)
if len(p.frames) != 1:
    fail("the same picture was sent %d times" % len(p.frames))

# a tap lands where the finger is, in the page's own pixels: move, press, release; then a fresh picture
p.say(t="tap", x=0.5, y=0.5)
until("press", lambda: logged("T1 Input.dispatchMouseEvent", type="mouseReleased"))
press = logged("T1 Input.dispatchMouseEvent", type="mousePressed")
if (press["x"], press["y"], press["button"], press["clickCount"]) != (500, 250, "left", 1):
    fail("press: %s" % press)
if not logged("T1 Input.dispatchMouseEvent", type="mouseMoved", x=500, y=250):
    fail("the pointer was not moved first")
p.frame(b"T1 frame 3")

# a drag scrolls: the wheel, by that share of the page; out of range values are held
p.say(t="wheel", x=0.25, y=0.5, dx=0, dy=0.1)
w = until("wheel", lambda: logged("T1 Input.dispatchMouseEvent", type="mouseWheel"))
if (w["x"], w["y"], w["deltaX"], w["deltaY"]) != (250, 250, 0, 50):
    fail("wheel: %s" % w)
p.say(t="tap", x=7, y=-3)
edge = until("held tap", lambda: logged("T1 Input.dispatchMouseEvent", type="mousePressed", x=999))
if edge["y"] != 0:
    fail("out of range tap: %s" % edge)

# text and keys
p.say(t="text", s="hola ñ")
if until("text", lambda: logged("T1 Input.insertText"))["text"] != "hola ñ":
    fail("typed text")
p.say(t="key", k="Enter")
down = until("enter", lambda: logged("T1 Input.dispatchKeyEvent", type="keyDown", key="Enter"))
if down.get("windowsVirtualKeyCode") != 13 or down.get("text") != "\r":
    fail("enter: %s" % down)
until("enter up", lambda: logged("T1 Input.dispatchKeyEvent", type="keyUp", key="Enter"))
p.say(t="key", k="Backspace")
until("backspace", lambda: logged("T1 Input.dispatchKeyEvent", type="keyDown", key="Backspace", windowsVirtualKeyCode=8))
before = len(log())
p.say(t="key", k="F12")
p.say(t="key", k="Control")
p.say(t="nonsense")
p.say(t="tap", x="a", y=None)

# an address: http(s) as written, a bare host gets https, anything else is searched (never file:, javascript:...)
p.say(t="go", url="https://example.org/a?b=1")
until("go", lambda: logged("T1 Page.navigate", url="https://example.org/a?b=1"))
p.say(t="go", url="example.com/x")
until("bare host", lambda: logged("T1 Page.navigate", url="https://example.com/x"))
p.say(t="go", url="file:///etc/x.txt")
until("file url", lambda: logged("T1 Page.navigate", url="https://www.google.com/search?q=file%3A%2F%2F%2Fetc%2Fx.txt"))
p.say(t="go", url="javascript:alert(1)")
until("js url", lambda: logged("T1 Page.navigate", url="https://www.google.com/search?q=javascript%3Aalert%281%29"))
p.say(t="go", url="kool and the gang")
until("words", lambda: logged("T1 Page.navigate", url="https://www.google.com/search?q=kool+and+the+gang"))
if any(" F12" in x or "Control" in x for x in log()[before:]):
    fail("an unknown key was pressed")

# history
p.say(t="back")
until("back", lambda: logged("T1 Page.navigateToHistoryEntry", entryId=7))
n = len(log())
p.say(t="fwd")  # nothing ahead
p.say(t="reload")
until("reload", lambda: logged("T1 Page.reload") is not None)
if any("navigateToHistoryEntry" in x for x in log()[n:]):
    fail("went forward with nothing ahead")

# the phone's view: the page takes the phone's size, says so, and says it is a phone; and back
p.say(t="mode", m="mob", w=412, h=800, dpr=2.625)
m = until("metrics", lambda: logged("T1 Emulation.setDeviceMetricsOverride"))
# the density stays the computer's own (0): frames embedded from other sites ignore an emulated one and come out
# a fraction of their size; the picture is enlarged to the phone's density when it is taken, and cut where the page
# is scrolled to (Chromium counts that cut from the top of the document, not of the window)
if (m["width"], m["height"], m["deviceScaleFactor"], m["mobile"]) != (412, 800, 0, True):
    fail("phone metrics: %s" % m)
until("phone picture", lambda: logged("T1 Page.captureScreenshot", clip={"x": 0, "y": 120, "width": 412, "height": 800, "scale": 2.625}))
ua = until("ua", lambda: logged("T1 Emulation.setUserAgentOverride"))["userAgent"]
if "Mobile Safari" not in ua or "Android" not in ua or "X11" in ua or "Chrome/159" not in ua:
    fail("phone user agent: %s" % ua)
until("touch", lambda: logged("T1 Emulation.setTouchEmulationEnabled", enabled=True))
p.got("view", m="mob", w=412, h=800)
p.say(t="tap", x=0.5, y=0.5)
until("phone tap", lambda: logged("T1 Input.dispatchMouseEvent", type="mousePressed", x=206, y=400))
p.say(t="mode", m="mob", w=5, h=99999, dpr=40)
held = until("held metrics", lambda: logged("T1 Emulation.setDeviceMetricsOverride", width=240))
if (held["height"], held["deviceScaleFactor"]) != (4000, 0):
    fail("held metrics: %s" % held)
until("held picture", lambda: logged("T1 Page.captureScreenshot", clip={"x": 0, "y": 120, "width": 240, "height": 4000, "scale": 4}))
# a tablet's view: a tablet's width, as tall as the phone's screen is to its width, so the picture covers it whole;
# it says it is a tablet (Android, not "Mobile") and is touched
p.say(t="mode", m="tab", w=412, h=800, dpr=2.625)
m = until("tablet metrics", lambda: logged("T1 Emulation.setDeviceMetricsOverride", width=820))
if (m["height"], m["deviceScaleFactor"], m["mobile"]) != (1592, 0, True):
    fail("tablet metrics: %s" % m)
ua = until("tablet ua", lambda: logged("T1 Emulation.setUserAgentOverride"))["userAgent"]
if "Android" not in ua or "Mobile" in ua or "X11" in ua:
    fail("tablet user agent: %s" % ua)
until("tablet picture", lambda: logged("T1 Page.captureScreenshot", clip={"x": 0, "y": 120, "width": 820, "height": 1592, "scale": 1.3189}))
p.got("view", m="tab", w=820, h=1592)
# a phone held sideways is a tablet held sideways
p.say(t="mode", m="tab", w=915, h=412, dpr=2.625)
until("tablet on its side", lambda: logged("T1 Emulation.setDeviceMetricsOverride", width=1180, height=531))
p.say(t="mode", m="tab", w=412, h=800, dpr=2.625)
until("tablet upright again", lambda: logged("T1 Emulation.setDeviceMetricsOverride", width=820, height=1592))

# a computer's view: a computer's width with the phone's shape too, its own user agent, a mouse, no scroll bars
# (hidden before the size is set, or they take their share), and never fewer pixels than the page has
p.say(t="mode", m="desk")
m = until("computer metrics", lambda: logged("T1 Emulation.setDeviceMetricsOverride", width=1280))
if (m["height"], m["deviceScaleFactor"], m["mobile"]) != (2485, 0, False):
    fail("computer metrics: %s" % m)
until("ua back", lambda: logged("T1 Emulation.setUserAgentOverride", userAgent=""))
until("touch off", lambda: logged("T1 Emulation.setTouchEmulationEnabled", enabled=False))
until("computer picture", lambda: logged("T1 Page.captureScreenshot", clip={"x": 0, "y": 120, "width": 1280, "height": 2485, "scale": 1}))
p.got("view", m="desk", w=1280, h=2485)
if logged("T1 Emulation.setVisibleSize") is not None:
    fail("the page was given a size back while the phone still looks at it")

# another tab: shown on the computer too, and the picture is now its own; an unknown one changes nothing
n = len(log())
p.say(t="tab", id="ZZ")
p.say(t="tab", id="T2")
until("activate", lambda: "activate T2" in log())
p.got("tabs", cur="T2")
p.frame(b"T2 frame 0")
if "activate ZZ" in log():
    fail("an unknown tab was activated")
# the tab it leaves is the computer's again, at the size it had: Chromium may leave it at the enlarged picture's
until("clear", lambda: any(x.startswith("T1 Emulation.clearDeviceMetricsOverride") for x in log()[n:]))
until("true size back", lambda: logged("T1 Emulation.setVisibleSize", width=1000, height=500))
# and the one it takes is seen the same way
until("T2 as a computer", lambda: logged("T2 Emulation.setDeviceMetricsOverride", width=1280, height=2485, mobile=False))
p.got("view", m="desk", w=1280, h=2485)
p.say(t="tap", x=0.1, y=0.1)
until("tap on T2", lambda: logged("T2 Input.dispatchMouseEvent", type="mousePressed", x=128, y=248))

# a new tab: opened the way Chromium asks (PUT), shown, and now the one in hand
p.say(t="new")
until("new tab", lambda: "new PUT about:blank" in log())
got = p.got("tabs", cur="N1")
if [t["id"] for t in got["tabs"]] != ["T1", "T2", "N1"]:
    fail("tabs after a new one: %s" % got)
p.frame(b"N1 frame")
# closing another tab keeps the one in hand; an unknown one closes nothing
p.say(t="close", id="ZZ")
p.say(t="close", id="T1")
until("close", lambda: "close T1" in log())
until("tabs without T1", lambda: [t["id"] for t in p.got("tabs", cur="N1")["tabs"]] == ["T2", "N1"] or p.pump() and None)
if "close ZZ" in log():
    fail("an unknown tab was closed")
# closing the one in hand moves to its neighbour, shown on the computer too
shown = log().count("activate T2")
p.say(t="close", id="N1")
until("close the one in hand", lambda: "close N1" in log())
until("neighbour shown", lambda: log().count("activate T2") > shown)
until("tabs without N1", lambda: [t["id"] for t in p.got("tabs", cur="T2")["tabs"]] == ["T2"] or p.pump() and None)
# the last tab stays: closing it would close the browser
p.say(t="close", id="T2")
p.say(t="tabs")
time.sleep(0.3)
if "close T2" in log():
    fail("the last tab was closed")

# paused: no more pictures are asked for until it resumes
p.say(t="pause", on=True)
time.sleep(0.3)
n = sum("captureScreenshot" in x for x in log())
time.sleep(0.3)
if sum("captureScreenshot" in x for x in log()) != n:
    fail("pictures are taken while paused")
p.say(t="pause", on=False)
until("resume", lambda: sum("captureScreenshot" in x for x in log()) > n)

# a tab asked for in hello
q = Phone(web, tab="T2")
q.got("tabs", cur="T2")
q.frame(b"T2 frame")

# a phone that leaves in its own view leaves the page as the computer had it
q.say(t="mode", m="mob", w=412, h=800, dpr=2)
# its page fixes its own width, wider than a phone: it is laid out at the phone's width all the same, without the
# computer's scroll bar
until("T2 laid out as wide as the phone", lambda: logged("T2 Emulation.setDeviceMetricsOverride", width=412, height=800, mobile=False))
until("T2 without scroll bars", lambda: logged("T2 Emulation.setScrollbarsHidden", hidden=True))
until("T2 phone picture", lambda: logged("T2 Page.captureScreenshot", clip={"x": 0, "y": 120, "width": 412, "height": 800, "scale": 1}))
q.got("view", m="mob", w=412, h=800)
if any(m.get("t") == "view" and m.get("w") == 1120 for m in q.msgs):
    fail("the phone was told the width the page fixed for itself")
n = len(log())
q.ws.close()
until("scroll bars back on leaving", lambda: any(x.startswith("T2 Emulation.setScrollbarsHidden") and json.loads(x.split(" ", 2)[2]) == {"hidden": False} for x in log()[n:]))
until("metrics dropped on leaving", lambda: any(x.startswith("T2 Emulation.clearDeviceMetricsOverride") for x in log()[n:]))
until("true size back on leaving", lambda: any(x.startswith("T2 Emulation.setVisibleSize") and json.loads(x.split(" ", 2)[2]) == {"width": 1015, "height": 500} for x in log()[n:]))

# the link switch: off refuses new viewers and drops the open ones
open(off, "w").close()
if not p.closed():
    fail("the link went off and the viewer stayed")
late = Phone(web)
late.got("no")
os.remove(off)

# Chromium without its debugging port
gone = Phone(dead_web)
if gone.got("err")["why"] != "nobrowser":
    fail("no Chromium, no word")

# a page laid out wider than the phone (no viewport of its own) still fills the phone's width, no more
v = B.Viewer(None, {"w": 412, "h": 800, "dpr": 2.625}, lambda: False)
v.mode, v.fit, v.view, v.at = "mob", True, (980, 1550), (0, 40)
if v.shot().get("clip") != {"x": 0, "y": 40, "width": 980, "height": 1550, "scale": 1.1036}:
    fail("a wide page's picture: %s" % v.shot())
v.fit = False
if "clip" in v.shot():
    fail("a page nobody asked a view of is cut")

# a phone that says its view in hello gets it from the first picture
h = Phone(web, tab="T1", extra={"m": "tab", "w": 412, "h": 800, "dpr": 2})
h.got("view", m="tab", w=820, h=1592)
if any(m.get("t") == "view" and m.get("m") == "desk" for m in h.msgs):
    fail("a view the phone did not ask for was shown first")
h.ws.close()

# which windows are browsers the phone may open, and which tab each shows
clients = [
    {"address": "0xa", "class": "chromium", "title": "Celebration - YouTube - Chromium", "workspace": {"id": 5}},
    {"address": "0xb", "class": "kitty", "title": "Toledo - Chromium", "workspace": {"id": 4}},
    {"address": "0xc", "class": "chromium", "title": "Something else - Chromium", "workspace": {"id": 2}},
    {"address": "0xd", "class": "chromium", "title": "Toledo - Chromium", "workspace": {"id": -98}},
]
tabs = [{"id": "T1", "title": "Celebration - YouTube", "host": "www.youtube.com"}, {"id": "T2", "title": "Toledo", "host": "es.wikipedia.org"}]
rows = B.windows(clients, tabs)
if rows != [{"a": "0xc", "ws": 2, "title": "Something else", "tab": ""},
            {"a": "0xa", "ws": 5, "title": "Celebration - YouTube", "tab": "T1"}]:
    fail("windows: %s" % rows)
# Chromium writes its titles HTML-escaped
if B.pages([{"type": "page", "id": "x", "title": "Kool &amp; The Gang", "url": "https://a.example/"}])[0]["title"] != "Kool & The Gang":
    fail("an escaped title")
if B.windows(clients, None) != []:
    fail("windows without Chromium's port")
# ...as rows of the phone's list of sessions: an agent of its own kind, never a kitty window's id
recs = B.sessions(clients, tabs)
if recs != [{"w": "0xc:0", "a": "0xc", "ws": 2, "agent": "web", "state": "", "title": "Something else", "last": "", "dir": ""},
            {"w": "0xa:0", "a": "0xa", "ws": 5, "agent": "web", "state": "", "title": "Celebration - YouTube", "last": "www.youtube.com", "dir": ""}]:
    fail("sessions: %s" % recs)
if B.sessions(clients, None) != []:
    fail("sessions without Chromium's port")
# a new window asked from the phone: the first browser on PATH, one closed argv; none installed, nothing runs
import tempfile
d = tempfile.mkdtemp()
with open(d + "/chromium", "w") as f:
    f.write('#!/bin/sh\necho "$0 $*" >> %s/log\n' % d)
os.chmod(d + "/chromium", 0o755)
path = os.environ["PATH"]
os.environ["PATH"] = d
if B.browser() != d + "/chromium":
    fail("browser: %r" % B.browser())
if not B.launch({"PATH": d}):
    fail("launch refused")
for _ in range(50):
    if os.path.exists(d + "/log"): break
    time.sleep(0.05)
if open(d + "/log").read() != d + "/chromium --new-window\n":
    fail("launch argv: %r" % open(d + "/log").read())
# from a service the browser would fall back to X11, and its window would not be the same kind: Wayland is named
os.remove(d + "/log")
B.launch({"PATH": d, "WAYLAND_DISPLAY": "wayland-1"})
for _ in range(50):
    if os.path.exists(d + "/log"): break
    time.sleep(0.05)
if open(d + "/log").read() != d + "/chromium --ozone-platform=wayland --new-window\n":
    fail("launch argv under Wayland: %r" % open(d + "/log").read())
# a browser's window is one whatever the case of its class (X11 says "Chromium")
if [r["a"] for r in B.windows([{"address": "0xe", "class": "Chromium", "title": "x - Chromium", "workspace": {"id": 3}}], [])] != ["0xe"]:
    fail("a window of class Chromium")
os.environ["PATH"] = d + "/none"
if B.browser() is not None or B.launch():
    fail("a browser where there is none")
os.environ["PATH"] = path
# vivac's own screen opens the page already as a phone and without the page's switch, and flips the view itself
page = B.PAGE if isinstance(B.PAGE, str) else B.PAGE.decode()
# a phone on its side is short: the lower bar goes up beside the address, so the picture keeps the height
if "orientation: landscape" not in page or 'id="low"' not in page:
    fail("the page has no layout for a phone on its side")
for part in ("window.vivacMode", '"mob"', "bare"):
    if part not in page:
        fail("the page lacks %s" % part)
print("ok")
CHECK
python3 "$sandbox/check.py" "$tool" "$web_port" "$dead_web" "$sandbox/calls" "$sandbox/link-off" ||
	{
		sed 's/^/  serve: /' "$sandbox/serve.log" >&2
		fail "the browser bridge failed"
	}
