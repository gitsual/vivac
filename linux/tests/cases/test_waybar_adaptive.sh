#!/usr/bin/env bash
set -Eeuo pipefail

# The Waybar config is rendered per machine: a laptop shows battery and
# backlight, a VM shows neither, and only NVIDIA machines poll nvidia-smi.
# Every render must be valid JSON in which each listed module is defined.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
renderer="$repo_root/scripts/render-config.sh"

sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-waybar.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT

fail() {
	printf '%s\n' "$1" >&2
	exit 1
}

render() {
	local archetype="$1" home="$sandbox/$1"
	mkdir -p -- "$home"
	# Stow first, as bootstrap does: the bar is only rendered once the scripts it calls exist.
	HOME="$home" XDG_STATE_HOME="$home/.state" "$repo_root/scripts/deploy.sh" --all >/dev/null || fail "stow failed for $archetype"
	HOME="$home" XDG_CONFIG_HOME="$home/.config" XDG_STATE_HOME="$home/.state" \
		FACTS_FILE="$repo_root/tests/golden/$archetype/hardware-facts" FACTS_OVERRIDE="$sandbox/none" \
		bash "$renderer" --deploy >/dev/null || fail "render failed for $archetype"
	printf '%s' "$home/.config/waybar/config"
}

# modules CONFIG — the module ids Waybar would place (a group's included), one per line, after
# checking that each one has a definition and the file parses.
modules() {
	python - "$1" <<'PY'
import json, sys
config = json.load(open(sys.argv[1]))
placed = config["modules-left"] + config["modules-center"] + config["modules-right"]
# A group places its own modules (the ten workspace buttons).
i = 0
while i < len(placed):
    if placed[i].startswith("group/") and placed[i] in config:
        placed[i + 1:i + 1] = config[placed[i]].get("modules", [])
    i += 1
missing = [m for m in placed if m not in config]
if missing:
    sys.exit(f"modules placed but not defined: {missing}")
print("\n".join(placed))
PY
}

expect() {
	local archetype="$1" present="$2" absent="$3" config listed module
	config="$(render "$archetype")"
	listed="$(modules "$config")" || fail "$archetype: $listed"
	for module in $present; do
		grep -Fxq "$module" <<<"$listed" || fail "$archetype: missing module $module"
	done
	for module in $absent; do
		grep -Fxq "$module" <<<"$listed" && fail "$archetype: unexpected module $module"
	done
	return 0
}

gauges='group/system cpu memory disk temperature custom/gpu'
expect vm-virtio 'network#wired custom/system pulseaudio custom/phone custom/power custom/weather hyprland/window' "battery backlight bluetooth $gauges"
expect laptop-intel 'network#wireless network#wired battery backlight bluetooth custom/system' "$gauges"
expect laptop-amd-hybrid 'battery backlight custom/system' "bluetooth $gauges"
expect desktop-nvidia 'network#wired custom/system' "network#wireless battery backlight bluetooth $gauges"
expect headless-unknown 'network#wired custom/power' "network#wireless battery backlight bluetooth $gauges"

# The system reading is one pill that opens its panel, like every other one:
# a click never unfolds it into separate gauges, so no drawer is left on the
# bar and none of the gauges it used to fold is defined.
system_pill='
import json, sys
config = json.load(open(sys.argv[1]))
assert not any("drawer" in v for v in config.values() if isinstance(v, dict)), "a drawer is left on the bar"
for gauge in sys.argv[2].split():
    assert gauge not in config, gauge + " is still defined"
system = config["custom/system"]
assert system["on-click"].endswith("vivac-panel system"), system
assert "on-click-right" not in system, system
hover = config.get("cffi/hover", {})
assert not {"cpu", "memory", "disk", "temperature", "custom-gpu"} & set(hover), hover
'
for archetype in vm-virtio desktop-nvidia laptop-amd-hybrid; do
	python -c "$system_pill" "$sandbox/$archetype/.config/waybar/config" "$gauges" ||
		fail "$archetype: the system pill unfolds or does not open its panel"
done

# Exactly one weather definition survives the guards. Both surviving would be
# a duplicate key, and neither would place a module with no definition — the
# two failures a pair of complementary guards can produce.
for archetype in vm-virtio laptop-intel; do
	count="$(grep -c '"custom/weather":' "$sandbox/$archetype/.config/waybar/config")"
	((count == 1)) || fail "$archetype: $count weather definitions survived the guards"
done

# The last placed module is never guarded, so the JSON array never ends in a
# comma whichever facts hold.
for archetype in vm-virtio laptop-intel; do
	tail -n1 <<<"$(modules "$sandbox/$archetype/.config/waybar/config")" | grep -Fxq 'custom/power' || fail "$archetype: custom/power is not last"
done

printf 'waybar: adaptive modules verified on 5 archetypes\n'
