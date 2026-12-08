"""Network: wired and Wi-Fi in one panel, with the dual-adapter Wi-Fi.

Replaces the rofi menus (wifi-menu.sh, wifi-dual-menu.sh, lan-menu.sh). Every
fact comes from NetworkManager through nmcli; the dual setup (internal card
plus the USB Alfa, two profiles for one SSID, the lower route metric carrying
the traffic) is read from the same wifi-dual.conf the bar module uses, never
copied. Nothing here keeps state NetworkManager does not.
"""
from __future__ import annotations

import json
import math
import os
import re
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from pathlib import Path

NMCLI = os.environ.get("VIVAC_NMCLI", "nmcli")
DUAL_CONF = Path(os.environ.get("VIVAC_WIFI_DUAL_CONF") or Path.home() / ".config/waybar/scripts/wifi-dual.conf")
GLYPH_WIFI, GLYPH_OFF, GLYPH_LOCK, GLYPH_LAN = "\U000F05A9", "\U000F05AA", "\U000F033E", "\U000F0200"
GLYPH_REFRESH, GLYPH_CHECK = "\U000F0450", "✓"


def _nm(*args: str, timeout: int = 15) -> tuple[int, str]:
    try:
        r = subprocess.run([NMCLI, *args], capture_output=True, text=True, timeout=timeout)
        return r.returncode, (r.stdout if r.returncode == 0 else (r.stderr or r.stdout))
    except (OSError, subprocess.TimeoutExpired) as e:
        return 1, str(e)


# Every nmcli costs about 100 ms of start-up, and the panel asks some thirty
# things. So the panel (KEEP > 0) keeps what it has read and reads side by
# side; the bar and the tests (KEEP = 0) read live every time. A reader that
# sets _fresh.since takes nothing read before that moment.
KEEP = 0.0
_READS: dict[tuple[str, ...], tuple[float, str]] = {}
_LOCKS: dict[tuple[str, ...], threading.Lock] = {}
_fresh = threading.local()


def _out(*args: str, timeout: int = 15) -> str:
    if not KEEP:
        rc, text = _nm(*args, timeout=timeout)
        return text if rc == 0 else ""
    since = getattr(_fresh, "since", 0.0)
    with _LOCKS.setdefault(args, threading.Lock()):  # two askers of one thing: one nmcli
        hit = _READS.get(args)
        if hit and hit[0] >= since and time.monotonic() - hit[0] < KEEP:
            return hit[1]
        rc, text = _nm(*args, timeout=timeout)
        text = text if rc == 0 else ""
        _READS[args] = (time.monotonic(), text)
        return text


def _together(jobs: list) -> list:
    """Run reads side by side, each one as fresh as its caller wants."""
    if len(jobs) < 2:
        return [job() for job in jobs]
    since = getattr(_fresh, "since", 0.0)

    def run(job):
        _fresh.since = since
        return job()
    with ThreadPoolExecutor(max_workers=8) as pool:
        return list(pool.map(run, jobs))


def prefetch(live: bool = False) -> None:
    """Read all the panel shows, at once. live: nothing kept from before."""
    was = getattr(_fresh, "since", 0.0)
    if live:
        _fresh.since = time.monotonic()
    try:
        devs = devices()
        _together([dual, radio_on,
                   *[lambda d=d.name: networks(d) for d in devs if d.kind == "wifi"],
                   *[lambda d=d.name: _ip(d) for d in devs if d.up and d.kind in ("wifi", "ethernet")]])
    finally:
        _fresh.since = was


def split_terse(line: str) -> list[str]:
    """nmcli -t separates fields with ':' and escapes a literal one as '\\:'."""
    return [f.replace("\\:", ":").replace("\\\\", "\\") for f in re.split(r"(?<!\\):", line)]


@dataclass
class Device:
    name: str
    kind: str  # "wifi" | "ethernet"
    state: str
    connection: str

    @property
    def up(self) -> bool:
        return self.state == "connected"


@dataclass
class Network:
    ssid: str
    signal: int
    security: str
    in_use: bool
    known: bool
    channel: str = ""
    freq: str = ""


def devices() -> list[Device]:
    out = []
    for line in _out("-t", "-f", "DEVICE,TYPE,STATE,CONNECTION", "device", "status").splitlines():
        f = split_terse(line)
        if len(f) >= 4 and f[1] in ("wifi", "ethernet") and not f[0].startswith(("veth", "docker", "br-")):
            out.append(Device(f[0], f[1], f[2], f[3]))
    return out


def wifi_profiles(dev: str) -> list[tuple[str, str]]:
    """Compatible (UUID, SSID) pairs, active first, then autoconnect priority.

    Connection IDs are user labels, not SSIDs. Never select another adapter's
    profile or let `device wifi connect` silently reuse an arbitrary old one.
    """
    profiles = []
    rows = [f for f in map(split_terse, _out("-t", "-f", "UUID,TYPE,DEVICE", "connection", "show").splitlines())
            if len(f) >= 3 and f[1] in ("wifi", "802-11-wireless")]
    detail = _together([lambda u=f[0]: _out(
        "-g", "connection.interface-name,802-11-wireless.ssid,connection.autoconnect-priority",
        "connection", "show", "uuid", u) for f in rows])
    for f, text in zip(rows, detail):
        values = text.splitlines()
        if len(values) < 3 or values[0] not in ("", "--", dev):
            continue
        try:
            priority = int(values[2])
        except ValueError:
            priority = 0
        profiles.append((f[2] == dev, priority, f[0], values[1]))
    profiles.sort(key=lambda p: (p[0], p[1]), reverse=True)
    return [(uuid, ssid) for _, _, uuid, ssid in profiles]


def networks(dev: str, rescan: bool = False) -> list[Network]:
    """Visible networks, one per SSID: the one in use first, then by signal.

    Without rescan this is what NetworkManager remembers, and at once. While
    connected it does not scan on its own, so that memory ages down to the
    network in use; rescan waits for a real scan, which takes a USB adapter
    about twelve seconds, and leaves NetworkManager's memory fresh."""
    known = {ssid for _, ssid in wifi_profiles(dev)}
    best: dict[str, Network] = {}
    for line in _out("-t", "-f", "IN-USE,SSID,SECURITY,SIGNAL,CHAN,FREQ", "device", "wifi", "list",
                     "ifname", dev, "--rescan", "yes" if rescan else "no",
                     timeout=SCAN_TIMEOUT if rescan else 15).splitlines():
        f = split_terse(line)
        if len(f) < 6 or not f[1]:
            continue
        sec = "" if f[2] in ("", "--") else f[2]
        n = Network(f[1], int(f[3] or 0), sec or "None", f[0].strip() == "*", f[1] in known, f[4], f[5])
        cur = best.get(n.ssid)
        if cur is None or (n.in_use, n.signal) > (cur.in_use, cur.signal):
            best[n.ssid] = n
    return sorted(best.values(), key=lambda n: (not n.in_use, -n.signal, n.ssid.lower()))


# A scan takes the radio off its channel for a moment, so the panel asks for
# one when it opens only if the last one is older than this, whichever panel
# window asked for it.
SCAN_EVERY, SCAN_TIMEOUT = 60, 40


def _scan_stamp() -> Path:
    return Path(os.environ.get("XDG_RUNTIME_DIR") or "/tmp") / "vivac-net-scan"


def scan_due(now: float | None = None) -> bool:
    try:
        last = float(_scan_stamp().read_text())
    except (OSError, ValueError):
        return True
    now = time.time() if now is None else now
    return not 0 <= now - last < SCAN_EVERY


def scan_done(now: float | None = None) -> None:
    try:
        _scan_stamp().write_text(str(time.time() if now is None else now))
    except OSError:
        pass


def needs_password(n: Network) -> bool:
    return n.security not in ("", "None") and not n.known



# The signal map: a half dial with the machine at the bottom centre and one dot
# per network, nearer the stronger its signal. Wi-Fi gives no direction, so a
# dot's bearing comes from its name and never moves between two drawings.
# windows/lib/NetIcons.psm1 (Get-NetSignalMap) places the dots the same way.
MAP_W, MAP_H, MAP_RINGS, MAP_LIMIT = 396, 88, (40, 70, 100), 12
# Enlarged, to work from it: the same dial this many times the size, with room
# for more networks and for a name beside the strongest ones.
MAP_BIG_H, MAP_BIG_SCALE, MAP_BIG_LIMIT, MAP_BIG_NAMES = 206, 1.9, 30, 10


@dataclass(frozen=True)
class MapDot:
    ssid: str
    signal: int
    in_use: bool
    x: float
    y: float


@dataclass(frozen=True)
class SignalMap:
    w: int
    h: int
    cx: float
    cy: float
    rings: tuple[int, ...]
    dots: tuple[MapDot, ...]


def _fnv1a(text: str) -> int:
    h = 0x811C9DC5
    for b in text.encode("utf-8"):
        h = ((h ^ b) * 0x01000193) & 0xFFFFFFFF
    return h


def signal_map(nets: list[Network], w: int = MAP_W, h: int = MAP_H, big: bool = False) -> SignalMap:
    """Where each network's dot goes: 25 px from the machine at full signal,
    100 px at none, on a bearing that keeps it inside the drawing. The big
    map is the same dial scaled, so a network keeps its bearing."""
    scale, limit = (MAP_BIG_SCALE, MAP_BIG_LIMIT) if big else (1.0, MAP_LIMIT)
    if big:
        h = MAP_BIG_H
    cx, cy = w / 2, h - 4.0
    low = math.radians(12)
    dots = []
    for n in nets[:limit]:
        r = scale * (100 - 0.75 * max(0, min(100, n.signal)))
        high = math.asin(min(1.0, (cy - 8) / r))
        key = _fnv1a(n.ssid)
        angle = low + ((key >> 1) % 1000) / 999 * (high - low)
        side = -1 if key & 1 else 1
        dots.append(MapDot(n.ssid, n.signal, n.in_use,
                           round(cx + side * r * math.cos(angle), 1), round(cy - r * math.sin(angle), 1)))
    return SignalMap(w, h, cx, cy, tuple(round(r * scale) for r in MAP_RINGS), tuple(dots))


def name_spots(m: SignalMap, width_of, limit: int = MAP_BIG_NAMES) -> list[tuple[MapDot, str, float, float]]:
    """Where the names of the enlarged map go: (dot, text, x, baseline) for the
    strongest networks, the one in use first. Neighbours crowd near the centre
    at full signal, so a name is written only where it sits on no other name or dot:
    right of its dot, else left of it, else nowhere (the tooltip still says)."""
    spots = []
    taken = [(o.x - 7, o.y - 7, o.x + 7, o.y + 7) for o in m.dots]
    for d in m.dots:
        if len(spots) >= limit:
            break
        text = d.ssid if len(d.ssid) <= 18 else d.ssid[:17] + "\u2026"
        width = width_of(text)
        for x in (d.x + 11, d.x - 11 - width):
            box = (x - 2, d.y - 9, x + width + 2, d.y + 5)
            if box[0] < 4 or box[2] > m.w - 4 or box[1] < 2:
                continue
            # The network in use is always named; the others make way for it.
            if not d.in_use and any(box[0] < t[2] and t[0] < box[2] and box[1] < t[3] and t[1] < box[3] for t in taken):
                continue
            taken.append(box)
            spots.append((d, text, x, d.y + 3.5))
            break
    return spots


def dot_at(m: SignalMap, x: float, y: float, reach: float = 10) -> MapDot | None:
    """The dot under a point of the map, the nearest within reach."""
    near = min(m.dots, key=lambda d: math.hypot(d.x - x, d.y - y), default=None)
    return near if near and math.hypot(near.x - x, near.y - y) <= reach else None


def connect(ssid: str, dev: str, password: str = "") -> str | None:
    """Activate the matching profile, explicitly saving a replacement password."""
    uuid = next((u for u, s in wifi_profiles(dev) if s == ssid), None)
    if uuid:
        if password:
            rc, why = _nm("connection", "modify", "uuid", uuid,
                          "802-11-wireless-security.psk", password,
                          "802-11-wireless-security.psk-flags", "0",
                          "connection.autoconnect", "yes")
            if rc:
                return why.strip() or "Could not save Wi-Fi credentials"
        rc, why = _nm("connection", "up", "uuid", uuid, "ifname", dev, timeout=90)
    else:
        args = ["device", "wifi", "connect", ssid]
        if password:
            args += ["password", password]
        rc, why = _nm(*args, "ifname", dev, timeout=90)
    return None if rc == 0 else why.strip().splitlines()[-1] if why.strip() else "failed"


def disconnect(dev: str) -> None:
    _nm("device", "disconnect", dev)


def forget(ssid: str) -> None:
    _nm("connection", "delete", "id", ssid)


def set_radio(on: bool) -> None:
    _nm("radio", "wifi", "on" if on else "off")


def radio_on() -> bool:
    return _out("radio", "wifi").strip() == "enabled"


# -- the dual Wi-Fi ---------------------------------------------------------

@dataclass
class Adapter:
    label: str  # "int" | "alfa"
    dev: str
    con: str
    state: str  # connected | connecting | disconnected | unavailable | missing
    signal: int = 0
    ip: str = ""


@dataclass
class Dual:
    adapters: list[Adapter] = field(default_factory=list)
    primary: str = "int"
    metrics: tuple[int, int] = (600, 700)


def _dual_conf() -> dict[str, str]:
    try:
        text = DUAL_CONF.read_text()
    except OSError:
        return {}
    return dict(re.findall(r"^([A-Z_]+)=(\S+)", text, re.M))


def _state(dev: str) -> str:
    s = _out("-g", "GENERAL.STATE", "device", "show", dev).strip()
    for prefix, name in (("100", "connected"), ("20", "unavailable"), ("30", "disconnected"), ("10", "unmanaged")):
        if s.startswith(prefix):
            return name
    return "missing" if not s else "connecting"


def _metric(con: str) -> int:
    try:
        return int(_out("-g", "ipv4.route-metric", "connection", "show", con).strip())
    except ValueError:
        return 0


def dual() -> Dual | None:
    """The two adapters, or None when this machine has no dual setup."""
    c = _dual_conf()
    if not all(k in c for k in ("INT_DEV", "INT_CON", "ALFA_DEV", "ALFA_CON")):
        return None
    d = Dual(metrics=(int(c.get("METRIC_PRIMARY", 600)), int(c.get("METRIC_BACKUP", 700))))
    def adapter(label, dev, con):
        a = Adapter(label, dev, con, _state(dev))
        if a.state == "connected":
            for line in _out("-t", "-f", "IN-USE,SIGNAL", "device", "wifi", "list", "ifname", dev,
                             "--rescan", "no").splitlines():
                f = split_terse(line)
                if f[0] == "*":
                    a.signal = int(f[1] or 0)
            a.ip = (_out("-g", "IP4.ADDRESS", "device", "show", dev).strip().splitlines() or [""])[0]
        return a
    one, two, ma, mb = _together([lambda: adapter("int", c["INT_DEV"], c["INT_CON"]),
                                  lambda: adapter("alfa", c["ALFA_DEV"], c["ALFA_CON"]),
                                  lambda: _metric(c["INT_CON"]), lambda: _metric(c["ALFA_CON"])])
    d.adapters += [one, two]
    d.primary = "alfa" if mb < ma else "int"
    route = _route_dev()
    for a in d.adapters:  # what the kernel really uses beats what the profiles ask for
        if a.dev == route:
            d.primary = a.label
    return d


def _route_dev() -> str:
    """The device of the lowest-metric default route: who carries traffic now."""
    try:
        text = subprocess.run(["ip", "-4", "route", "show", "default"], capture_output=True, text=True,
                              timeout=4).stdout
    except (OSError, subprocess.TimeoutExpired):
        return ""
    best = None
    for line in text.splitlines():
        m, dv = re.search(r"metric (\d+)", line), re.search(r"dev (\S+)", line)
        if dv and (best is None or int(m.group(1) if m else 0) < best[0]):
            best = (int(m.group(1) if m else 0), dv.group(1))
    return best[1] if best else ""


def set_primary(which: str) -> None:
    """Make one card carry the traffic and the other the backup (route metrics;
    `device reapply` moves the routes without dropping the link)."""
    c = _dual_conf()
    first, second = (("INT", "ALFA") if which == "int" else ("ALFA", "INT"))
    hi, lo = c.get("METRIC_PRIMARY", "600"), c.get("METRIC_BACKUP", "700")
    for key, metric, prio in ((first, hi, "10"), (second, lo, "5")):
        _nm("connection", "modify", c[f"{key}_CON"], "ipv4.route-metric", metric, "ipv6.route-metric", metric,
            "connection.autoconnect-priority", prio)
    for key in (first, second):
        _nm("device", "reapply", c[f"{key}_DEV"])


def toggle_adapter(a: Adapter) -> None:
    if a.state == "connected":
        _nm("connection", "down", a.con)
    else:
        _nm("connection", "up", a.con, "ifname", a.dev)


# -- the bar ----------------------------------------------------------------

def _ip(dev: str) -> str:
    lines = _out("-g", "IP4.ADDRESS", "device", "show", dev).strip().splitlines()
    return lines[0].split("|")[0].split("/")[0] if lines else ""


def eth_speed(dev: str) -> str:
    try:
        mbps = int(Path(f"/sys/class/net/{dev}/speed").read_text())
    except (OSError, ValueError):
        return ""
    return f"{mbps // 1000} Gbps" if mbps >= 1000 else f"{mbps} Mbps"


def waybar(args: list[str] | None = None) -> int:
    """One pill for the network: the Wi-Fi that carries traffic (a bar of its
    signal, the SSID in the tooltip), else the cable, else a crossed glyph."""
    from .kit import T

    devs = devices()
    d = dual()
    wifi = [x for x in devs if x.kind == "wifi" and x.up]
    wired = [x for x in devs if x.kind == "ethernet" and x.up]
    lines = [f"{x.name}: {x.connection} {_ip(x.name)}".strip() for x in wifi + wired]
    if d:
        lines.append("Wi-Fi dual: " + T("net.primary_is", d.primary.upper()))
        lines += [f"  {a.label.upper():5} {a.state} {a.dev}" + (f"  {a.signal}%  {a.ip}" if a.signal else "")
                  for a in d.adapters]
    if wifi:
        sig = next((a.signal for a in (d.adapters if d else []) if a.dev == wifi[0].name and a.signal), 0)
        text, cls = GLYPH_WIFI + (f" {sig}%" if sig else ""), "wifi"
    elif wired:
        text, cls = GLYPH_LAN, "wired"
    else:
        text, cls = GLYPH_OFF, "down"
    print(json.dumps({"text": text, "tooltip": "\n".join(lines) or T("net.none"), "class": cls}, ensure_ascii=False))
    return 0


# -- the panel --------------------------------------------------------------

def _css(p: dict[str, str]) -> str:
    return f"""
.vivac .panel {{ border-radius: 12px; padding: 12px; box-shadow: inset 0 -3px {p['accent']}; }}
.vivac .title {{ font-size: 13px; }}
.vivac .subtitle {{ font-size: 11px; }}
.vivac .head-glyph {{ font-size: 16px; min-width: 24px; min-height: 24px; }}
.vivac .net-card {{ background: {p['surface']}; border-radius: 10px; padding: 12px; }}
.vivac .net-card.cur {{ box-shadow: inset 0 -2px {p['accent']}; }}
.vivac .net-ssid {{ font-size: 13px; font-weight: 700; color: {p['text']}; }}
.vivac .net-sec {{ font-size: 11px; color: {p['textSecondary']}; }}
.vivac .net-state {{ font-size: 11px; color: {p['success']}; border: 1px solid {p['success']};
  border-radius: 6px; padding: 1px 8px; }}
.vivac .net-cell {{ background: none; padding: 0; }}
.vivac .net-cell-k {{ font-size: 11px; color: {p['textSecondary']}; }}
.vivac .net-cell-v {{ font-size: 13px; color: {p['text']}; }}
.vivac .net-tabs {{ background: {p['surface']}; border-radius: 10px; padding: 2px; }}
.vivac button.net-tab {{ min-height: 20px; padding: 0 8px; border-radius: 8px; border: none; box-shadow: none;
  background: transparent; color: {p['textSecondary']}; font-size: 13px; }}
.vivac button.net-tab.sel {{ background: {p['surfaceAlt']}; color: {p['text']};
  box-shadow: inset 0 -2px {p['accent']}; }}
.vivac button.action {{ min-height: 28px; padding: 0 12px; border-radius: 8px; font-size: 13px; }}
.vivac button.action.danger {{ background: transparent; border: 1px solid {p['alert']}; color: {p['alert']}; }}
.vivac .net-pw {{ background: {p['surface']}; border-radius: 12px; padding: 10px; }}
.vivac switch:checked {{ background: {p['actionFill']}; }}
.vivac switch:checked slider {{ background: {p['actionText']}; }}
.vivac .net-err {{ color: {p['alert']}; font-size: 12px; }}
"""


def tab_for(args: list[str]) -> str:
    """The tab a launch names: "ethernet" (or "eth") for the wired button,
    anything else Wi-Fi, the panel's first tab."""
    return "eth" if args and args[0] in ("ethernet", "eth") else "wifi"


def main(*args: str) -> int:
    # The reads start now and run while GTK loads: the panel opens drawn.
    global KEEP
    KEEP = 30.0
    first = threading.Thread(target=prefetch, daemon=True)
    first.start()

    from .kit import SETTINGS, T, gtk_kit
    from .draw import rgb

    k = gtk_kit()
    Gtk, GLib = k.Gtk, k.GLib
    panel = k.Panel("network", GLYPH_WIFI, T("net.title"), "",
                    hints=[("Tab", T("net.key.move")), ("Enter", T("net.key.connect")),
                           ("F5", T("net.key.scan")), ("Esc", T("net.key.close"))], width=420)
    provider = Gtk.CssProvider()
    provider.load_from_string(_css(panel.p))
    Gtk.StyleContext.add_provider_for_display(k.Gdk.Display.get_default(), provider,
                                              Gtk.STYLE_PROVIDER_PRIORITY_USER + 1)
    st = {"tab": tab_for(list(args)), "root": None, "ask": None, "err": "", "busy": False, "sig": None,
          "big": False, "scanning": False, "reading": False}

    def clear(box):
        c = box.get_first_child()
        while c:
            n = c.get_next_sibling()
            box.remove(c)
            c = n

    def bg(fn, then=None):
        def work():
            r = fn()
            prefetch(live=True)
            GLib.idle_add(lambda: (then(r) if then else None, fill(True), False)[2])
        st["busy"] = True
        threading.Thread(target=work, daemon=True).start()

    def btn(label, cb, kind=""):
        b = Gtk.Button(label=label)
        b.add_css_class("action")
        if kind:
            b.add_css_class(kind)
        b.connect("clicked", lambda *_: cb())
        return b

    def cell(key, value):
        c = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, hexpand=True)
        c.add_css_class("net-cell")
        a = Gtk.Label(label=key, xalign=0)
        a.add_css_class("net-cell-k")
        b = Gtk.Label(label=value, xalign=0, ellipsize=3)
        b.add_css_class("net-cell-v")
        c.append(a)
        c.append(b)
        return c

    def tabs(devs):
        row = Gtk.Box(spacing=0, homogeneous=True)
        row.add_css_class("net-tabs")
        eth = [x for x in devs if x.kind == "ethernet"]
        for key, label in (("wifi", T("net.tab.wifi")), ("eth", T("net.tab.eth"))):
            b = Gtk.Button(label=label)
            b.add_css_class("net-tab")
            if st["tab"] == key:
                b.add_css_class("sel")
            b.connect("clicked", lambda _b, kk=key: (st.update(tab=kk, ask=None, err=""), fill(True)))
            row.append(b)
        return row

    def wifi_body(devs):
        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        wifis = [x for x in devs if x.kind == "wifi"]
        d = dual()
        on = radio_on()
        card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        card.add_css_class("net-card")
        carrying = next((x for x in wifis if x.up and (not d or x.name == next(
            (a.dev for a in d.adapters if a.label == d.primary), x.name))), next((x for x in wifis if x.up), None))
        # The compact card of the design: name, security and state on a line,
        # the figures on another, the three actions under them. The radio's
        # switch lives in the panel's header.
        st["quiet"] = True
        st["sw"].set_active(on)
        st["quiet"] = False
        nets = networks(carrying.name) if carrying else []
        cur = next((n for n in nets if n.in_use), None)
        head = Gtk.Box(spacing=8)
        ssid = Gtk.Label(label=(carrying.connection if carrying else (T("net.disconnected") if on else T("net.radio_off"))),
                         xalign=0, ellipsize=3, hexpand=True)
        ssid.add_css_class("net-ssid")
        head.append(ssid)
        if carrying:
            card.add_css_class("cur")
            if cur and cur.security != "None":
                sec = Gtk.Label(label=cur.security)
                sec.add_css_class("net-sec")
                head.append(sec)
            state = Gtk.Label(label=f"\u25cf {T('net.state.connected')}", valign=Gtk.Align.CENTER)
            state.add_css_class("net-state")
            head.append(state)
        card.append(head)
        if carrying and cur:
            ghz = f"{float(cur.freq.split()[0]) / 1000:g} GHz" if cur.freq[:1].isdigit() else cur.freq
            grid = Gtk.Grid(column_spacing=12, column_homogeneous=True)
            grid.attach(cell(T("net.signal"), f"{cur.signal} %"), 0, 0, 1, 1)
            grid.attach(cell(T("net.band"), ghz), 1, 0, 1, 1)
            grid.attach(cell(T("net.ip"), _ip(carrying.name) or "\u2013"), 2, 0, 2, 1)
            card.append(grid)
            acts = Gtk.Box(spacing=12, homogeneous=True)
            acts.append(btn(T("net.disconnect"), lambda: bg(lambda: disconnect(carrying.name))))
            acts.append(btn(T("net.settings"), lambda: subprocess.Popen(["nm-connection-editor"])))
            acts.append(btn(T("net.forget"), lambda: bg(lambda: forget(carrying.connection)), "danger"))
            card.append(acts)
        body.append(card)
        if d:
            body.append(k.section(T("net.dual"), len(d.adapters)))
            for a in d.adapters:
                is_p = a.label == d.primary
                tag = k.badge(T("net.carries") if is_p else T("net.backup"), "ok" if is_p else "info")
                name = T("net.card_int") if a.label == "int" else T("net.card_alfa")
                sub = f"{a.dev} · {T('net.state.' + a.state)}" + (f" · {a.signal} %" if a.signal else "")
                block = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
                block.add_css_class("net-card")
                block.append(k.row(GLYPH_WIFI if a.state == "connected" else GLYPH_OFF, name, sub, end=tag))
                if a.state != "unmanaged":
                    acts = Gtk.Box(spacing=8, homogeneous=True)
                    if not is_p and a.state == "connected":
                        acts.append(btn(T("net.make_primary"), lambda a=a: bg(lambda: set_primary(a.label)), "primary"))
                    acts.append(btn(T("net.off") if a.state == "connected" else T("net.on"),
                                    lambda a=a: bg(lambda: toggle_adapter(a))))
                    block.append(acts)
                body.append(block)
        if carrying or wifis:
            scan_dev = (carrying or wifis[0]).name
            nets = nets or networks(scan_dev)
            head = k.section(T("net.available"), len(nets))
            if st["scanning"]:
                head.append(k.badge(T("net.scanning"), "info"))
            body.append(head)
            lst = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
            for n in nets:
                lst.append(net_row(n, scan_dev))
                if st["ask"] == n.ssid:
                    lst.append(pw_box(n, scan_dev))
            if st["err"]:
                e = Gtk.Label(label=st["err"], xalign=0, wrap=True)
                e.add_css_class("net-err")
                lst.append(e)
            body.append(k.scroller(lst, 300))
            if on and nets:
                body.prepend(map_area(nets, scan_dev))
        return body

    # The map is a control too: a press enlarges it, and on the enlarged one a
    # press on a dot does what its row in the list does, anywhere else folds
    # it back. The list stays the keyboard's way to the same networks.
    def map_area(nets, dev):
        m = signal_map(nets, big=st["big"])
        by_ssid = {n.ssid: n for n in nets}
        label = T("net.map", len(m.dots)) + " \u00b7 " + T("net.map.fold" if st["big"] else "net.map.grow")
        area = Gtk.DrawingArea(content_width=m.w, content_height=m.h, hexpand=True,
                               accessible_role=Gtk.AccessibleRole.IMG, has_tooltip=True)
        area.update_property([Gtk.AccessibleProperty.LABEL], [label])
        p = panel.p

        def draw(_area, cr, w, h):
            ox = (w - m.w) / 2
            cr.new_sub_path()
            for cx_, cy_, a in ((w - 10, 10, -90), (w - 10, h - 10, 0), (10, h - 10, 90), (10, 10, 180)):
                cr.arc(cx_, cy_, 10, math.radians(a), math.radians(a + 90))
            cr.close_path()
            cr.set_source_rgba(*rgb(p["surface"]))
            cr.fill_preserve()
            cr.clip()
            cr.translate(ox, 0)
            cr.set_line_width(1)
            for r, alpha in zip(m.rings, (0.22, 0.15, 0.10)):
                cr.set_source_rgba(*rgb(p["text"], alpha))
                cr.arc(m.cx, m.cy, r, math.pi, 2 * math.pi)
                cr.stroke()
            for d in m.dots:
                if d.in_use:
                    cr.set_source_rgba(*rgb(p["accent"]))
                    cr.set_line_width(1.5)
                    cr.move_to(m.cx, m.cy)
                    cr.line_to(d.x, d.y)
                    cr.stroke()
            grow = 1.5 if st["big"] else 1
            for d in reversed(m.dots):
                cr.set_source_rgba(*rgb(p["accent"] if d.in_use else p["textSecondary"], 1 if d.in_use else 0.75))
                cr.arc(d.x, d.y, (4.5 if d.in_use else 3) * grow, 0, 2 * math.pi)
                cr.fill()
            if st["big"]:
                cr.set_font_size(10)
                for d, name, x, y in name_spots(m, lambda t: cr.text_extents(t).x_advance):
                    cr.set_source_rgba(*rgb(p["text"] if d.in_use else p["textSecondary"]))
                    cr.move_to(x, y)
                    cr.show_text(name)
            cr.set_source_rgba(*rgb(p["text"]))
            cr.arc(m.cx, m.cy, 3.5, 0, 2 * math.pi)
            cr.fill()

        def tip(widget, x, y, _keyboard, tooltip):
            hit = dot_at(m, x - (widget.get_width() - m.w) / 2, y)
            tooltip.set_text(f"{hit.ssid} \u00b7 {hit.signal} %" if hit else label)
            return True

        def press(_gesture, _n, x, y):
            hit = dot_at(m, x - (area.get_width() - m.w) / 2, y) if st["big"] else None
            if hit and hit.ssid in by_ssid:
                activate(by_ssid[hit.ssid], dev)
            else:
                st["big"] = not st["big"]
                fill(True)

        area.set_draw_func(draw)
        area.connect("query-tooltip", tip)
        area.set_cursor_from_name("pointer")
        click = Gtk.GestureClick()
        click.connect("released", press)
        area.add_controller(click)
        return area

    def activate(n, dev):
        if n.in_use:
            return
        if needs_password(n):
            st["ask"] = None if st["ask"] == n.ssid else n.ssid
            fill(True)
        else:
            bg(lambda: connect(n.ssid, dev), lambda why: st.update(
                err=why or "", ask=n.ssid if why and n.security != "None" else None))

    def net_row(n, dev):
        lock = Gtk.Label(label=GLYPH_LOCK if n.security != "None" else "")
        end = Gtk.Box(spacing=8)
        end.append(Gtk.Label(label=f"{n.signal} %"))
        end.append(lock)
        sub = (f"{GLYPH_CHECK} {T('net.connected')}" if n.in_use else
               (T("net.saved") if n.known else T("net.protected", n.security) if n.security != "None" else T("net.open")))
        return k.row(GLYPH_WIFI, n.ssid, sub, end=end, selected=n.in_use, on_activate=lambda: activate(n, dev))

    def pw_box(n, dev):
        box = Gtk.Box(spacing=8)
        box.add_css_class("net-pw")
        entry = Gtk.Entry(visibility=False, hexpand=True, placeholder_text=T("net.password"))
        entry.set_input_purpose(Gtk.InputPurpose.PASSWORD)

        def join(*_):
            pw = entry.get_text()
            if pw:
                st["ask"] = None
                bg(lambda: connect(n.ssid, dev, pw), lambda why: st.update(err=why or ""))
        entry.connect("activate", join)
        box.append(entry)
        box.append(btn(T("net.join"), join, "primary"))
        GLib.idle_add(lambda: (entry.grab_focus(), False)[1])
        return box

    def eth_body(devs):
        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        eths = [x for x in devs if x.kind == "ethernet"]
        if not eths:
            lab = Gtk.Label(label=T("net.no_cable"), xalign=0.5)
            lab.add_css_class("empty")
            body.append(lab)
        for e in eths:
            card = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
            card.add_css_class("net-card")
            card.append(k.row(GLYPH_LAN, e.connection or e.name,
                              f"{e.name} · {T('net.state.' + e.state) if e.up else e.state}",
                              end=k.badge(T("net.connected") if e.up else T("net.no_link"), "ok" if e.up else "info")))
            if e.up:
                grid = Gtk.Box(spacing=8, homogeneous=True)
                grid.append(cell(T("net.speed"), eth_speed(e.name) or "–"))
                grid.append(cell(T("net.ip"), _ip(e.name) or "–"))
                card.append(grid)
            acts = Gtk.Box(spacing=8, homogeneous=True)
            acts.append(btn(T("net.disconnect") if e.up else T("net.connect"),
                            lambda e=e: bg(lambda: disconnect(e.name) if e.up else _nm("device", "connect", e.name)),
                            "primary"))
            acts.append(btn(T("net.settings"), lambda: subprocess.Popen(["nm-connection-editor"])))
            card.append(acts)
            body.append(card)
        return body

    def fill(force=False):
        st["busy"] = False
        root = st["root"]
        devs = devices()
        sig = (st["tab"], st["ask"], st["err"], [(x.name, x.state, x.connection) for x in devs],
               dual() and [(a.state, a.signal) for a in dual().adapters], radio_on())
        if not force and sig == st["sig"]:
            return True
        st["sig"] = sig
        clear(root)
        wifi = next((x for x in devs if x.kind == "wifi" and x.up), None)
        eth = next((x for x in devs if x.kind == "ethernet" and x.up), None)
        panel.subtitle.set_label(" · ".join(
            [f"Wi-Fi: {wifi.connection}" if wifi else "Wi-Fi: –",
             f"{T('net.tab.eth')}: {eth_speed(eth.name) or T('net.connected')}" if eth else f"{T('net.tab.eth')}: –"]))
        root.append(tabs(devs))
        root.append(wifi_body(devs) if st["tab"] == "wifi" else eth_body(devs))
        return True

    # The rest of the networks: a real scan, in the background, when the panel
    # opens (if the last one is not fresh), once a minute while it stays open,
    # and at once on F5. The list is drawn again when the scan is back, never
    # under a password being typed.
    def scan(force=False):
        if st["scanning"] or not (force or scan_due()) or not radio_on():
            return
        wifis = [x.name for x in devices() if x.kind == "wifi" and x.state not in ("unmanaged", "unavailable")]
        if not wifis:
            return

        def work():
            for dev in wifis:
                networks(dev, rescan=True)
            scan_done()
            prefetch(live=True)
            GLib.idle_add(lambda: (st.update(scanning=False),
                                   fill(True) if not st["ask"] and not st["busy"] else None, False)[2])
        st["scanning"] = True
        threading.Thread(target=work, daemon=True).start()

    # What changed outside the panel: read off the interface's thread, drawn
    # only if something is different. The interface never waits for nmcli.
    def refresh():
        if st["reading"] or st["busy"] or st["ask"]:
            return

        def work():
            prefetch(live=True)
            GLib.idle_add(lambda: (st.update(reading=False),
                                   fill() if not st["busy"] and not st["ask"] else None, False)[2])
        st["reading"] = True
        threading.Thread(target=work, daemon=True).start()

    def tick():
        scan()
        refresh()
        return True

    def build(_panel):
        root = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        root.set_margin_top(12)
        st["root"] = root
        sw = Gtk.Switch(valign=Gtk.Align.CENTER)
        sw.connect("state-set", lambda _s, v: (None if st.get("quiet") else bg(lambda: set_radio(v)), False)[1])
        st["sw"] = sw
        panel.header_end.append(sw)
        first.join(5)
        scan()
        fill(True)
        GLib.timeout_add_seconds(4, tick)
        key = Gtk.EventControllerKey()
        key.connect("key-pressed", lambda _c, kv, *_: (scan(force=True), fill(True), True)[2] if kv == 0xffc2 else False)
        GLib.idle_add(lambda: (panel.window.add_controller(key) if panel.window else None, False)[1])
        return root

    panel.on_build = build

    # Open already, and the pointer rests on the other network button: go to
    # its tab (lib/bar-hover passes the button's arguments with --hover).
    def to_tab(hover_args):
        tab = tab_for(hover_args)
        if tab != st["tab"] and st["root"] is not None:
            st.update(tab=tab, ask=None, err="")
            fill(True)
    panel.on_hover_args = to_tab
    return panel.run()


if __name__ == "__main__":
    sys.exit(main())
