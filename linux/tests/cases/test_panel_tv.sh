#!/usr/bin/env bash
set -Eeuo pipefail

# The TV panel (vivac-panel tv), without a screen: its model follows what
# `vivac-tv status` says. The subtitle, the screen of the drawing (off,
# standby, on with app, resolution, volume, muted: only what the TV said), the
# information rows, the remote (power always works, the rest only with the TV
# on and paired) and the app buttons (only installed apps) each run exactly
# their `vivac-tv` line; the drawing renders for every state.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}

VIVAC_LANG=en /usr/bin/python3 -I - "$repo_root/lib" <<'PY' || fail 'the TV panel broke its rules'
import sys
sys.path.insert(0, sys.argv[1])
from vivacpanel import tv

on = {"power": "on", "paired": True, "name": '65" Neo QLED', "model": "TQ65QN73HAUXXC", "resolution": "3840x2160",
      "network": "wireless", "volume": 30, "muted": False, "host": "192.168.1.128",
      "app": {"id": "3201907018807", "name": "Netflix"},
      "apps": [{"id": "3201907018807", "name": "Netflix"}, {"id": "111299001912", "name": "YouTube"}]}
standby = dict(on, power="standby", volume=None, muted=None, app=None, apps=[])
off = dict(standby, power="off", name=None, model=None, resolution=None, network=None, host=None, paired=False)

assert tv.subtitle(on) == '65" Neo QLED · ' + tv.T("tv.on") + " · 30 %", tv.subtitle(on)
assert tv.subtitle(dict(on, muted=True)).endswith(tv.T("tv.muted"))
assert tv.subtitle(dict(on, volume=None, muted=None)) == '65" Neo QLED · ' + tv.T("tv.on")
assert tv.subtitle(standby) == '65" Neo QLED · ' + tv.T("tv.standby")
assert tv.subtitle(off) == tv.T("tv.title") + " · " + tv.T("tv.off"), tv.subtitle(off)

s = tv.screen(on)
assert s == {"mode": "on", "app": "Netflix", "resolution": "3840x2160", "volume": 30, "muted": False}, s
assert tv.screen(dict(on, muted=True))["muted"] is True
assert tv.screen(dict(on, volume=None))["volume"] is None
for st, mode in ((standby, "standby"), (off, "off")):
    s = tv.screen(st)
    assert s["mode"] == mode and s["app"] is None and s["volume"] is None and not s["muted"], s

rows = tv.info_rows(on)
assert rows[0] == (tv.T("tv.panel.model"), "TQ65QN73HAUXXC") and (tv.T("tv.panel.network"), tv.T("tv.panel.wireless")) in rows
assert tv.info_rows(off) == []

cells = tv.buttons(on)
names = [[b.key if b else "" for b in row] for row in cells]
assert names == tv.REMOTE, names
by_key = {b.key: b for row in cells for b in row if b}
tool = "/x/vivac-tv"
assert tv.command(by_key["vol_up"], tool) == [tool, "key", "KEY_VOLUP"]
assert tv.command(by_key["ok"], tool) == [tool, "key", "KEY_ENTER"]
assert tv.command(by_key["back"], tool) == [tool, "key", "KEY_RETURN"]
assert tv.command(by_key["power"], tool) == [tool, "off"]
assert tv.command(tv.buttons(standby)[0][0], tool) == [tool, "on"]
assert tv.enabled(off, tv.buttons(off)[0][0])  # power is the way in
assert not tv.enabled(off, by_key["home"]) and not tv.enabled(standby, by_key["home"])
assert tv.enabled(on, by_key["home"]) and not tv.enabled(dict(on, paired=False), by_key["home"])
apps = tv.app_buttons(on)
assert [tv.command(a, tool) for a in apps] == [[tool, "app", "3201907018807"], [tool, "app", "111299001912"]]
assert tv.app_buttons(off) == []

# the drawing renders in every state, inside its surface
import cairo
for st in (off, standby, on, dict(on, muted=True), dict(on, app=None, resolution=None, volume=None)):
    img = cairo.ImageSurface(cairo.FORMAT_ARGB32, 412, 208)
    cr = cairo.Context(img)
    calls = []
    tv.draw_tv(cr, 412, 208, tv.screen(st),
               {"bg": "#101010", "line": "#303030", "accent": "#c0a060", "alert": "#c05050"},
               lambda *a, **k: calls.append(a[1]) or 10, lambda cr, x, y, w, h, r: cr.rectangle(x, y, w, h),
               lambda c, a=1.0: (0.5, 0.5, 0.5, a))
    if st["power"] == "on":
        assert (st["app"] or {}).get("name", tv.T("tv.on")) in calls or st["app"] is None
PY
