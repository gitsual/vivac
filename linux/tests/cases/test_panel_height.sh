#!/usr/bin/env bash
set -Eeuo pipefail

# A panel is as tall as the space under the bar of the monitor it opens on:
# the focused one in Hyprland, in logical pixels (its height over its scale),
# less that monitor's reserved top and a 12 px margin. Another monitor never
# shrinks it: with the phone as a screen (1080 px at scale 2, 540 logical)
# a panel on the computer's 1080 px screen was cut at 480 px. Without
# Hyprland, the tallest monitor GTK reports.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"

/usr/bin/python3 - "$repo_root/lib" <<'PY'
import sys
sys.path.insert(0, sys.argv[1])
from vivacpanel.kit import panel_height

pc = {"name": "HDMI-A-1", "height": 1080, "scale": 1.0, "reserved": [0, 42, 0, 0], "focused": True}
phone = {"name": "VIVAC-PHONE", "height": 1080, "scale": 2.0, "reserved": [0, 34, 0, 0], "focused": False}

def check(got, want, what):
    if got != want:
        sys.exit(f"{what}: {got}, want {want}")

check(panel_height([pc, phone], [1080, 540]), 1080 - 48 - 12, "the computer's screen, phone as a screen too")
check(panel_height([dict(pc, focused=False), dict(phone, focused=True)], [1080, 540]), 540 - 48 - 12,
      "a panel on the phone's screen fits the phone")
check(panel_height([dict(pc, height=1440, reserved=[0, 60, 0, 0])], [1440]), 1440 - 60 - 12,
      "a taller bar reserves more")
check(panel_height(None, [1080, 540]), 1080 - 48 - 12, "no Hyprland: the tallest monitor")
check(panel_height(None, []), 1080 - 48 - 12, "nothing known: a 1080 px screen")
check(panel_height([dict(pc, height=320)], [320]), 300, "never under 300 px")
print("ok panel height: focused monitor, logical pixels, its own bar")
PY
