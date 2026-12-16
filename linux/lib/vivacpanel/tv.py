"""vivac-panel tv: the TV as a panel of the common design: a vector drawing of
the set as it is now, what it said about itself, and the remote.

Everything comes from vivac-tv: `status` (power, model, resolution, network,
volume, mute, the app in front, the apps installed) and `key`, `on`/`off`,
`app` for the actions, so the bar, this panel and the command line act the
same. The panel refreshes after each action; what the TV does not say is not
shown (no volume bar without a volume).
"""
from __future__ import annotations

import json
import subprocess
import threading
from dataclasses import dataclass
from pathlib import Path

from .kit import T

GLYPH = {"tv": "\U000F0502", "power": "\U000F0425", "source": "\U000F0793", "home": "\U000F02DC",
         "back": "\U000F004D", "up": "\U000F0143", "down": "\U000F0140", "left": "\U000F0141",
         "right": "\U000F0142", "play": "\U000F040A", "pause": "\U000F03E4", "vol_down": "\U000F075E",
         "vol_up": "\U000F075D", "mute": "\U000F0581"}


@dataclass
class Button:
    key: str  # what the button is called
    label: str
    glyph: str
    action: list[str]  # the vivac-tv arguments


# The remote, row by row, three columns; "" is an empty cell. The d-pad takes
# the middle three rows with OK in the centre.
REMOTE = [
    ["power", "source", "home"],
    ["", "up", ""],
    ["left", "ok", "right"],
    ["", "down", ""],
    ["back", "play", "pause"],
    ["vol_down", "mute", "vol_up"],
]
KEYS = {"source": "KEY_SOURCE", "home": "KEY_HOME", "back": "KEY_RETURN", "up": "KEY_UP", "down": "KEY_DOWN",
        "left": "KEY_LEFT", "right": "KEY_RIGHT", "ok": "KEY_ENTER", "play": "KEY_PLAY", "pause": "KEY_PAUSE",
        "vol_down": "KEY_VOLDOWN", "vol_up": "KEY_VOLUP", "mute": "KEY_MUTE"}
ARROWS = ("up", "down", "left", "right")


def tool() -> str:
    return str(Path.home() / ".local" / "bin" / "vivac-tv")


def load_status(path: str | None = None) -> dict:
    """`vivac-tv status`, or the TV as off and unpaired when it does not answer."""
    empty = {"power": "off", "paired": False, "name": None, "model": None, "resolution": None, "network": None,
             "volume": None, "muted": None, "app": None, "apps": [], "host": None}
    try:
        out = subprocess.run([path or tool(), "status"], capture_output=True, text=True, timeout=20).stdout
        data = json.loads(out)
        return {**empty, **data} if isinstance(data, dict) else empty
    except (OSError, subprocess.SubprocessError, ValueError):
        return empty


def power_word(st: dict) -> str:
    return T({"on": "tv.on", "standby": "tv.standby"}.get(st.get("power"), "tv.off"))


def subtitle(st: dict) -> str:
    parts = [st.get("name") or T("tv.title"), power_word(st)]
    if st.get("power") == "on":
        if st.get("muted"):
            parts.append(T("tv.muted"))
        elif isinstance(st.get("volume"), int):
            parts.append(f"{st['volume']} %")
    return " · ".join(parts)


def screen(st: dict) -> dict:
    """What the drawing shows: only what the TV said."""
    mode = st.get("power") if st.get("power") in ("on", "standby") else "off"
    on = mode == "on"
    app = st.get("app") or {}
    return {"mode": mode, "app": app.get("name") if on else None, "resolution": st.get("resolution") if on else None,
            "volume": st.get("volume") if on and isinstance(st.get("volume"), int) else None,
            "muted": bool(st.get("muted")) if on and st.get("muted") is not None else False}


def info_rows(st: dict) -> list[tuple[str, str]]:
    """(label, value) for what the TV said about itself, in order."""
    net = {"wireless": T("tv.panel.wireless"), "wired": T("tv.panel.wired")}.get(st.get("network") or "", st.get("network"))
    rows = [(T("tv.panel.model"), st.get("model")), (T("tv.panel.resolution"), st.get("resolution")),
            (T("tv.panel.network"), net), (T("tv.panel.address"), st.get("host"))]
    return [(k, str(v)) for k, v in rows if v]


def buttons(st: dict) -> list[list[Button | None]]:
    """The remote as rows of cells; the volume and keys follow the TV's state
    only in that nothing is sent to a TV that is off (see enabled())."""
    rows = []
    for names in REMOTE:
        row: list[Button | None] = []
        for n in names:
            if not n:
                row.append(None)
            elif n == "power":
                on = st.get("power") == "on"
                row.append(Button(n, T("tv.panel.turn_off" if on else "tv.panel.turn_on"), GLYPH[n], ["off" if on else "on"]))
            elif n == "ok":
                row.append(Button(n, T("tv.panel.ok"), "", ["key", KEYS[n]]))
            elif n in ("up", "down", "left", "right"):
                # the d-pad reads by its arrows, as on the remote
                row.append(Button(n, "", GLYPH[n], ["key", KEYS[n]]))
            else:
                row.append(Button(n, T(f"tv.panel.{n}"), GLYPH[n], ["key", KEYS[n]]))
        rows.append(row)
    return rows


def enabled(st: dict, b: Button) -> bool:
    """Power always works (it is the way in); the rest need a TV that is on
    and a paired remote."""
    if b.key == "power":
        return True
    return st.get("power") == "on" and bool(st.get("paired"))


def app_buttons(st: dict) -> list[Button]:
    # the store name, without its tagline ("Spotify - Música y podcasts")
    return [Button(a["id"], a["name"].split(" - ")[0], "", ["app", a["id"]]) for a in st.get("apps") or []]


def command(button: Button, path: str | None = None) -> list[str]:
    return [path or tool(), *button.action]


# ------------------------------------------------------------------ drawing

def draw_tv(cr, w: float, h: float, scr: dict, pal: dict, text, rounded, rgb) -> None:
    """The set, flat: a bezel, the screen, two feet. On a 8 px grid; the
    screen is dark when off, shows a standby light on the bezel in standby,
    and the app, resolution and volume when on."""
    def fill(colour: str) -> None:
        cr.set_source_rgba(*rgb(pal.get(colour, colour)))
        cr.fill()

    foot_h, bezel = 8, 8
    set_w = w - 2 * 16
    set_h = h - foot_h - 8
    x0, y0 = (w - set_w) / 2, 0
    rounded(cr, x0, y0, set_w, set_h, 8)
    fill("line")
    sx, sy, sw, sh = x0 + bezel, y0 + bezel, set_w - 2 * bezel, set_h - 2 * bezel
    rounded(cr, sx, sy, sw, sh, 4)
    on = scr["mode"] == "on"
    fill("accent" if on else "bg")
    # feet
    for fx in (x0 + 3 * 8, x0 + set_w - 3 * 8 - 40):
        cr.rectangle(fx, set_h, 40, foot_h)
        fill("line")
    if scr["mode"] == "standby":
        cr.arc(x0 + set_w / 2, y0 + set_h - bezel / 2, 3, 0, 6.2832)
        fill("alert")
    if not on:
        return
    ink = "bg"
    cy = sy + sh / 2
    label = scr["app"] or T("tv.on")
    text(cr, label, sx + sw / 2, cy - (8 if scr["resolution"] else 0), 24, ink, bold=True, anchor="middle")
    if scr["resolution"]:
        text(cr, scr["resolution"], sx + sw / 2, cy + 20, 13, ink, anchor="middle")
    if scr["muted"]:
        text(cr, GLYPH["mute"] + " " + T("tv.muted"), sx + sw / 2, sy + sh - 16, 13, ink, anchor="middle")
    elif scr["volume"] is not None:
        bx, bw, by = sx + 16, sw - 80, sy + sh - 16
        text(cr, f"{scr['volume']} %", sx + sw - 16, by, 13, ink, bold=True, anchor="end")
        rounded(cr, bx, by - 3, bw, 6, 3)
        cr.set_source_rgba(*rgb(pal["bg"], 0.35))
        cr.fill()
        rounded(cr, bx, by - 3, max(6, bw * scr["volume"] / 100), 6, 3)
        fill("bg")


def extra_css(p: dict[str, str]) -> str:
    return f"""
.vivac .rkey {{ background: {p['surface']}; border-radius: 10px; border: none; box-shadow: none;
  min-height: 48px; padding: 0 8px; color: {p['text']}; }}
.vivac .rkey:hover {{ background: {p['surfaceAlt']}; }}
.vivac .rkey:disabled {{ opacity: 0.38; }}
.vivac .rkey.power {{ background: {p['alert']}; color: {p['bg']}; }}
.vivac .rkey.ok {{ background: {p['actionFill']}; color: {p['actionText']}; font-weight: 700; }}
.vivac .rkey .rglyph {{ font-size: 18px; }}
.vivac .rkey .rname {{ font-size: 13px; }}
.vivac .infokey {{ font-size: 13px; color: {p['textSecondary']}; }}
.vivac .infoval {{ font-size: 13px; color: {p['text']}; }}
.vivac .outcome {{ font-size: 13px; color: {p['alert']}; margin-top: 8px; }}
"""


def main() -> int:
    from . import gfx
    from .kit import gtk_kit, palette

    k = gtk_kit()
    Gtk, Gdk, GLib = k.Gtk, k.Gdk, k.GLib
    pal = palette()
    g = gfx.helpers(Gtk, pal)
    state = {"st": load_status()}
    holder: dict = {}

    panel = k.Panel("tv", GLYPH["tv"], T("tv.title"), subtitle(state["st"]),
                    [("←↑↓→", T("tv.hint.move")), ("⏎", T("tv.hint.ok")), ("+ −", T("tv.hint.volume")),
                     ("M", T("tv.hint.mute")), ("Esc", T("power.hint.close"))], width=460)

    def refresh(delay: int = 700) -> None:
        def work():
            import time
            time.sleep(delay / 1000)
            st = load_status()
            GLib.idle_add(lambda: (apply(st), False)[1])
        threading.Thread(target=work, daemon=True).start()

    def apply(st: dict) -> None:
        state["st"] = st
        panel.subtitle.set_label(subtitle(st))
        render_body()

    def run(action: list[str]) -> None:
        def work():
            try:
                done = subprocess.run([tool(), *action], capture_output=True, timeout=30)
                ok = done.returncode == 0
            except (OSError, subprocess.SubprocessError):
                ok = False
            GLib.idle_add(lambda: (holder["out"].set_label("" if ok else T("tv.failed")), False)[1])
            refresh(1500 if action[0] in ("on", "off") else 500)
        threading.Thread(target=work, daemon=True).start()

    def draw(_a, cr, w, h) -> None:
        draw_tv(cr, w, h, screen(state["st"]), pal, g.text, g.rounded, g.rgb)

    def render_body() -> None:
        body = holder["body"]
        while (child := body.get_first_child()) is not None:
            body.remove(child)
        st = state["st"]
        body.append(k.section(T("tv.panel.screen")))
        area = Gtk.DrawingArea(content_height=208, hexpand=True)
        area.set_draw_func(draw)
        holder["area"] = area
        body.append(area)
        rows = info_rows(st)
        if rows:
            grid = Gtk.Grid(column_spacing=16, row_spacing=4)
            grid.set_margin_top(16)
            for i, (key, val) in enumerate(rows):
                a, b = Gtk.Label(label=key, xalign=0), Gtk.Label(label=val, xalign=0, hexpand=True)
                a.add_css_class("infokey")
                b.add_css_class("infoval")
                grid.attach(a, 0, i, 1, 1)
                grid.attach(b, 1, i, 1, 1)
            body.append(grid)
        if not st.get("paired"):
            body.append(k.badge(T("tv.unpaired"), "warn"))
        body.append(k.section(T("tv.panel.remote")))
        grid = Gtk.Grid(column_spacing=8, row_spacing=8, column_homogeneous=True)
        for r, row in enumerate(buttons(st)):
            for c, b in enumerate(row):
                if b is None:
                    continue
                grid.attach(make_button(st, b), c, r, 1, 1)
        body.append(grid)
        apps = app_buttons(st)
        if apps and st.get("power") == "on":
            body.append(k.section(T("tv.panel.apps"), len(apps)))
            agrid = Gtk.Grid(column_spacing=8, row_spacing=8, column_homogeneous=True)
            for i, b in enumerate(apps):
                agrid.attach(make_button(st, b), i % 3, i // 3, 1, 1)
            body.append(agrid)
        out = Gtk.Label(xalign=0, wrap=True)
        out.add_css_class("outcome")
        holder["out"] = out
        body.append(out)

    def make_button(st: dict, b: Button):
        btn = Gtk.Button()
        btn.add_css_class("rkey")
        if b.key in ("power", "ok"):
            btn.add_css_class(b.key)
        col = Gtk.Box(spacing=8, halign=Gtk.Align.CENTER, valign=Gtk.Align.CENTER)
        if b.glyph:
            gl = Gtk.Label(label=b.glyph)
            gl.add_css_class("rglyph")
            col.append(gl)
        n = Gtk.Label(label=b.label, ellipsize=3)
        n.add_css_class("rname")
        col.append(n)
        btn.set_child(col)
        btn.set_sensitive(b.key in KEYS and enabled(st, b) or b.key == "power" or b.action[0] == "app" and st.get("power") == "on")
        btn.set_focusable(False)
        btn.connect("clicked", lambda _b: run(b.action))
        return btn

    def build(_panel):
        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        holder["body"] = body
        render_body()
        GLib.idle_add(attach)
        return body

    def attach():
        keys = Gtk.EventControllerKey()
        keys.set_propagation_phase(Gtk.PropagationPhase.CAPTURE)
        keys.connect("key-pressed", on_key)
        panel.window.add_controller(keys)
        return False

    def on_key(_c, keyval, _code, _mods):
        if state["st"].get("power") != "on" or not state["st"].get("paired"):
            return False
        table = {Gdk.KEY_Up: "up", Gdk.KEY_Down: "down", Gdk.KEY_Left: "left", Gdk.KEY_Right: "right",
                 Gdk.KEY_Return: "ok", Gdk.KEY_KP_Enter: "ok", Gdk.KEY_plus: "vol_up", Gdk.KEY_KP_Add: "vol_up",
                 Gdk.KEY_minus: "vol_down", Gdk.KEY_KP_Subtract: "vol_down", Gdk.KEY_m: "mute", Gdk.KEY_BackSpace: "back"}
        name = table.get(keyval)
        if name is None:
            return False
        run(["key", KEYS[name]])
        return True

    provider = Gtk.CssProvider()
    provider.load_from_string(extra_css(pal))
    Gtk.StyleContext.add_provider_for_display(Gdk.Display.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_USER)
    panel.on_build = build
    return panel.run()
