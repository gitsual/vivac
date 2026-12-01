"""vivac-panel sessions: the owner's session photos (~/bin/sesiones, not part
of vivac: the bar shows its button only with bar_owner_scripts=yes) as a
panel of the common design, where the button used to ask in rofi.

What it shows comes from the tool itself: `sesiones waybar` says when the
last photo was taken, `sesiones lista` gives every photo kept (saved and the
timer's), the one a plain restore would pick selected first, and
`sesiones ver --foto` lists the chosen photo's windows, read here by
workspace. Restoring reopens every window in the chosen photo, open or not,
so it takes a second press, the way the power panel asks before a restart;
saving is one press.
"""
from __future__ import annotations

import json
import os
import re
import subprocess
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from pathlib import Path

from .kit import T

GLYPH = {"sessions": "\U000F0193", "restore": "\U000F0450", "save": "\U000F0193", "workspace": "\U000F0570", "auto": "\U000F0150"}
WINDOW_LINE = re.compile(r"^\s*\[(\d+)\]\s+(.+?)\s*$")
TAKEN_LINE = re.compile(r"^\S.*?(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?)")


@dataclass
class Photo:
    taken: str = ""
    windows: list[tuple[int, str]] = field(default_factory=list)


class Restore:
    """Two presses: the first arms (the panel says what comes back), the
    second restores. Esc or another button disarms."""

    def __init__(self) -> None:
        self.armed = False

    def press(self) -> bool:
        if self.armed:
            self.armed = False
            return True
        self.armed = True
        return False

    def cancel(self) -> None:
        self.armed = False


def tool() -> str:
    return os.environ.get("VIVAC_SESIONES") or str(Path.home() / "bin" / "sesiones")


def available() -> bool:
    return os.access(tool(), os.X_OK)


def parse_ver(text: str) -> Photo:
    photo = Photo()
    for line in text.splitlines():
        m = WINDOW_LINE.match(line)
        if m:
            photo.windows.append((int(m.group(1)), m.group(2)))
            continue
        t = TAKEN_LINE.match(line)
        if t and not photo.taken:
            photo.taken = t.group(1)
    return photo


def by_workspace(windows: list[tuple[int, str]]) -> list[tuple[int, list[str]]]:
    groups: dict[int, list[str]] = {}
    for ws, title in windows:
        groups.setdefault(ws, []).append(title)
    return sorted(groups.items())


def facts(bar: dict) -> list[str]:
    """The lines of the bar's tooltip that describe the photo, not the ones
    that explain the clicks (the panel has its own buttons for those)."""
    lines = str(bar.get("tooltip", "")).splitlines()[1:]
    return [line for line in lines if line and not re.match(r"^(Clic|Click)\b", line)]


def command(action: str, tool: str | None = None, photo: str | None = None) -> list[str]:
    path = tool or globals()["tool"]()
    args = [path, {"save": "guardar", "restore": "restaurar", "view": "ver", "list": "lista"}[action]]
    return args + ["--foto", photo] if photo and action in ("restore", "view") else args


def parse_list(text: str) -> list[dict]:
    """`sesiones lista`: a JSON list of photos; anything else is no photos."""
    try:
        items = json.loads(text or "[]")
    except ValueError:
        return []
    if not isinstance(items, list):
        return []
    return [i for i in items if isinstance(i, dict) and i.get("path")]


def default_index(items: list[dict]) -> int:
    """The photo a plain restore would pick, else the newest; -1 with none."""
    if not items:
        return -1
    return next((n for n, i in enumerate(items) if i.get("default")), 0)


def step(items: list[dict], index: int, delta: int) -> int:
    return max(0, min(len(items) - 1, index + delta))


def describe(item: dict, now: datetime | None = None) -> tuple[str, str]:
    """A photo's row: when (today, yesterday or the date) over what it is."""
    now = now or datetime.now()
    try:
        when = datetime.fromisoformat(item.get("fecha", ""))
    except (TypeError, ValueError):
        when = None
    if when is None:
        name = str(item.get("file", ""))
    elif when.date() == now.date():
        name = T("sessions.today", f"{when:%H:%M}")
    elif when.date() == (now - timedelta(days=1)).date():
        name = T("sessions.yesterday", f"{when:%H:%M}")
    else:
        name = f"{when:%d/%m %H:%M}"
    parts = [T("sessions.kind.auto" if item.get("kind") == "auto" else "sessions.kind.manual"),
             T("sessions.count_one") if int(item.get("windows", 0)) == 1 else T("sessions.count", int(item.get("windows", 0)))]
    if item.get("previous_boot"):
        parts.append(T("sessions.previous_boot"))
    return name, " · ".join(parts)


def _run(args: list[str], timeout: int = 20) -> str:
    try:
        return subprocess.run(args, capture_output=True, text=True, timeout=timeout).stdout
    except (OSError, subprocess.SubprocessError):
        return ""


def load() -> tuple[list[dict], list[str]]:
    photos = parse_list(_run(command("list")))
    try:
        bar = json.loads(_run([tool(), "waybar"]) or "{}")
    except ValueError:
        bar = {}
    return photos, facts(bar if isinstance(bar, dict) else {})


def load_photo(path: str) -> Photo:
    return parse_ver(_run(command("view", photo=path)))


def extra_css(p: dict[str, str]) -> str:
    return f"""
.vivac .confirm {{ background: alpha({p['alert']}, 0.18); border-radius: 10px; padding: 10px 14px;
  box-shadow: inset 0 0 0 1px {p['alert']}; margin-top: 12px; }}
.vivac .confirm .ctext {{ font-size: 13px; font-weight: 700; color: {p['alert']}; }}
.vivac .fact {{ font-size: 13px; color: {p['textSecondary']}; }}
.vivac .wsname {{ font-size: 12px; font-weight: 700; color: {p['accent']}; }}
.vivac .wtitle {{ font-size: 13px; color: {p['text']}; }}
.vivac .photos .row {{ padding: 6px 10px; }}
.vivac .outcome {{ font-size: 13px; color: {p['success']}; margin-top: 10px; }}
"""


def main() -> int:
    from .kit import gtk_kit, palette

    k = gtk_kit()
    Gtk, Gdk, GLib = k.Gtk, k.Gdk, k.GLib
    restore = Restore()
    photos, lines = load() if available() else ([], [])
    state = {"index": default_index(photos), "photo": Photo()}
    widgets: dict = {}

    def chosen() -> dict | None:
        return photos[state["index"]] if 0 <= state["index"] < len(photos) else None

    subtitle = lines[0] if lines else (T("sessions.none") if available() else T("sessions.missing"))
    panel = k.Panel("sessions", GLYPH["sessions"], T("sessions.title"), subtitle,
                    [("\u2191\u2193", T("sessions.pick")), ("R", T("sessions.restore")),
                     ("G", T("sessions.save")), ("Esc", T("power.hint.close"))],
                    width=480)

    def clear(box) -> None:
        child = box.get_first_child()
        while child is not None:
            nxt = child.get_next_sibling()
            box.remove(child)
            child = nxt

    def paint() -> None:
        widgets["confirm"].set_visible(restore.armed)
        widgets["ctext"].set_label(T("sessions.confirm", len(state["photo"].windows)))
        widgets["restore"].set_sensitive(bool(state["photo"].windows))

    def paint_photos() -> None:
        box = widgets["photos"]
        clear(box)
        for n, item in enumerate(photos):
            name, sub = describe(item)
            row = k.row(GLYPH["auto"] if item.get("kind") == "auto" else GLYPH["save"],
                             name, sub, selected=n == state["index"],
                             on_activate=lambda n=n: choose(n), tooltip=item.get("path", ""))
            box.append(row)
            if n == state["index"]:  # focused, so the scroller keeps it in view
                GLib.idle_add(lambda r=row: (r.grab_focus(), False)[1])

    def paint_windows() -> None:
        box = widgets["windows"]
        clear(box)
        windows = state["photo"].windows
        widgets["wsection"].set_visible(bool(windows))
        widgets["wcount"].set_label(str(len(windows)))
        for ws, titles in by_workspace(windows):
            head = Gtk.Label(label=T("sessions.workspace", ws), xalign=0)
            head.add_css_class("wsname")
            box.append(head)
            for title in titles:
                t = Gtk.Label(label=title, xalign=0, ellipsize=3)
                t.add_css_class("wtitle")
                t.set_margin_start(12)
                box.append(t)

    def choose(n: int) -> None:
        item = photos[n] if 0 <= n < len(photos) else None
        state["index"] = n
        state["photo"] = load_photo(item["path"]) if item else Photo()
        restore.cancel()
        paint_photos()
        paint_windows()
        paint()

    def do_restore() -> None:
        item = chosen()
        if not item or not state["photo"].windows:
            return
        if not restore.press():
            paint()
            return
        log = Path.home() / ".sesiones" / "sesiones.log"
        log.parent.mkdir(parents=True, exist_ok=True)
        with open(log, "a", encoding="utf-8") as out:
            subprocess.Popen(command("restore", photo=item["path"]), start_new_session=True, stdout=out, stderr=out)
        panel.window.close()

    def do_save() -> None:
        restore.cancel()
        paint()
        ok = subprocess.run(command("save"), capture_output=True, timeout=60).returncode == 0 if available() else False
        subprocess.run(["pkill", "-RTMIN+9", "waybar"], capture_output=True)
        widgets["outcome"].set_label(T("sessions.saved") if ok else T("sessions.save_failed"))
        widgets["outcome"].set_visible(True)
        if ok:  # the new photo joins the list, selected
            photos[:] = parse_list(_run(command("list")))
            choose(default_index(photos))

    def build(_panel):
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        for line in lines[1:]:
            f = Gtk.Label(label=line, xalign=0, wrap=True)
            f.add_css_class("fact")
            box.append(f)
        if photos:
            box.append(k.section(T("sessions.photos"), len(photos)))
        plist = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        plist.add_css_class("photos")
        widgets["photos"] = plist
        box.append(k.scroller(plist, 220))
        wsection = k.section(T("sessions.windows"), 0)
        widgets["wsection"] = wsection
        widgets["wcount"] = wsection.get_last_child()
        box.append(wsection)
        listing = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        widgets["windows"] = listing
        box.append(k.scroller(listing, 260))
        actions = Gtk.Box(spacing=8, homogeneous=True)
        actions.set_margin_top(12)
        r = Gtk.Button(label=T("sessions.restore"))
        r.add_css_class("action")
        r.add_css_class("primary")
        r.connect("clicked", lambda *_: do_restore())
        widgets["restore"] = r
        s = Gtk.Button(label=T("sessions.save"))
        s.add_css_class("action")
        s.set_sensitive(available())
        s.connect("clicked", lambda *_: do_save())
        actions.append(r)
        actions.append(s)
        box.append(actions)
        confirm = Gtk.Box(spacing=10)
        confirm.add_css_class("confirm")
        ctext = Gtk.Label(xalign=0, hexpand=True, wrap=True)
        ctext.add_css_class("ctext")
        widgets["ctext"] = ctext
        confirm.append(ctext)
        confirm.set_visible(False)
        widgets["confirm"] = confirm
        box.append(confirm)
        outcome = Gtk.Label(xalign=0)
        outcome.add_css_class("outcome")
        outcome.set_visible(False)
        widgets["outcome"] = outcome
        box.append(outcome)
        choose(state["index"])
        GLib.idle_add(attach)
        return box

    def attach():
        keys = Gtk.EventControllerKey()
        keys.set_propagation_phase(Gtk.PropagationPhase.CAPTURE)
        keys.connect("key-pressed", on_key)
        panel.window.add_controller(keys)
        return False

    def on_key(_c, keyval, _code, _mods):
        if keyval == Gdk.KEY_Escape and restore.armed:
            restore.cancel()
            paint()
            return True
        if keyval in (Gdk.KEY_Up, Gdk.KEY_Down) and photos:
            choose(step(photos, state["index"], -1 if keyval == Gdk.KEY_Up else 1))
            return True
        if keyval in (Gdk.KEY_r, Gdk.KEY_R, Gdk.KEY_Return, Gdk.KEY_KP_Enter):
            do_restore()
            return True
        if keyval in (Gdk.KEY_g, Gdk.KEY_G):
            do_save()
            return True
        return False

    provider = Gtk.CssProvider()
    provider.load_from_string(extra_css(palette()))
    Gtk.StyleContext.add_provider_for_display(Gdk.Display.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_USER)
    panel.on_build = build
    return panel.run()
