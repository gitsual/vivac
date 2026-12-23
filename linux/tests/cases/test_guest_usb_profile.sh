#!/usr/bin/env bash
# The fake base is written out literally: its $ expands when systemd reads it.
# shellcheck disable=SC2016
set -Eeuo pipefail

# The guest USB image: `guest-usb/build.sh --assemble DIR` turns an archiso base profile into the vivac guest
# profile. Checked against a small fake base, so it needs no archiso, no privilege and no network: the packages the
# guest needs are listed once each, both firmware kinds boot it, it logs in as an unprivileged user, Tailscale keeps
# no state on the medium, and no credential is baked into the tree.

repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
tool="$repo_root/guest-usb/build.sh"
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-guest-usb.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
fail() {
	printf '%s\n' "$1" >&2
	exit 1
}

base="$sandbox/base"
mkdir -p "$base/airootfs/etc/systemd/system/getty@tty1.service.d" \
	"$base/airootfs/etc/systemd/system/multi-user.target.wants" \
	"$base/airootfs/etc/systemd/network" \
	"$base/efiboot/loader/entries" "$base/syslinux"
printf 'base\nlinux\nmesa\n' >"$base/packages.x86_64"
cat >"$base/profiledef.sh" <<'BASE'
iso_name="archlinux"
iso_label="ARCH_202601"
iso_publisher="Arch Linux <https://archlinux.org>"
iso_application="Arch Linux Live/Rescue DVD"
bootmodes=('bios.syslinux'
           'uefi.systemd-boot')
airootfs_image_tool_options=('-comp' 'xz' '-Xbcj' 'x86,arm64' '-b' '1M' '-Xdict-size' '1M')
file_permissions=(
  ["/etc/shadow"]="0:0:400"
)
BASE
printf '[Service]\nExecStart=\nExecStart=-/usr/bin/agetty --noreset --noclear --autologin root - ${TERM}\n' \
	>"$base/airootfs/etc/systemd/system/getty@tty1.service.d/autologin.conf"
printf '[Match]\nName=en*\n' >"$base/airootfs/etc/systemd/network/20-ethernet.network"
ln -s /usr/lib/systemd/system/systemd-networkd.service \
	"$base/airootfs/etc/systemd/system/multi-user.target.wants/systemd-networkd.service"
ln -s /usr/lib/systemd/system/iwd.service "$base/airootfs/etc/systemd/system/multi-user.target.wants/iwd.service"
ln -s /usr/lib/systemd/system/sshd.service "$base/airootfs/etc/systemd/system/multi-user.target.wants/sshd.service"
printf 'title    Arch Linux install medium (%%ARCH%%, UEFI)\noptions  archisobasedir=%%INSTALL_DIR%%\n' \
	>"$base/efiboot/loader/entries/01-archiso-linux.conf"
printf 'MENU LABEL Arch Linux install medium (%%ARCH%%, BIOS)\n' >"$base/syslinux/archiso_sys-linux.cfg"

out="$sandbox/profile"
GUEST_USB_BASE="$base" bash "$tool" --assemble "$out" >/dev/null || fail "build.sh --assemble failed"

pkgs="$out/packages.x86_64"
for p in base linux mesa hyprland kitty moonlight-qt tailscale networkmanager pipewire-pulse wireplumber \
	vulkan-intel vulkan-radeon intel-media-driver bluez bluez-utils linux-firmware qrencode; do
	n="$(grep -cx -- "$p" "$pkgs" || true)"
	[[ "$n" == 1 ]] || fail "package $p listed $n times, expected once"
done

grep -q '^iso_name="vivac-guest"$' "$out/profiledef.sh" || fail "iso_name is not vivac-guest"
grep -q "bios.syslinux" "$out/profiledef.sh" || fail "BIOS boot mode lost"
grep -q "uefi.systemd-boot" "$out/profiledef.sh" || fail "UEFI boot mode lost"
grep -q "'zstd'" "$out/profiledef.sh" || fail "image is not zstd compressed"
grep -q '\["/usr/local/bin/vivac-guest-session"\]="0:0:755"' "$out/profiledef.sh" ||
	fail "session script is not marked executable"
bash -n "$out/profiledef.sh" || fail "profiledef.sh no longer parses"

grep -q -- '--autologin vivac ' "$out/airootfs/etc/systemd/system/getty@tty1.service.d/autologin.conf" ||
	fail "tty1 does not log in as vivac"
grep -q -- '--autologin root' "$out/airootfs/etc/systemd/system/getty@tty1.service.d/autologin.conf" &&
	fail "tty1 still logs in as root"
grep -q '^u vivac ' "$out/airootfs/etc/sysusers.d/vivac-guest.conf" || fail "the vivac user is not declared"

grep -q -- '--state=mem:' "$out/airootfs/etc/systemd/system/tailscaled.service.d/ephemeral.conf" ||
	fail "tailscaled would keep its state on the medium"
wants="$out/airootfs/etc/systemd/system/multi-user.target.wants"
for unit in NetworkManager tailscaled bluetooth; do
	[[ -L "$wants/$unit.service" ]] || fail "$unit is not enabled"
done
[[ ! -e "$wants/systemd-networkd.service" && ! -L "$wants/systemd-networkd.service" ]] ||
	fail "systemd-networkd still enabled next to NetworkManager"
[[ ! -L "$wants/iwd.service" ]] || fail "iwd still enabled next to NetworkManager"
[[ -z "$(ls -A "$out/airootfs/etc/systemd/network")" ]] || fail "networkd profiles left behind"
[[ "$(readlink "$out/airootfs/etc/systemd/system/systemd-networkd.service")" == /dev/null ]] ||
	fail "systemd-networkd is not masked"
# A borrowed network is not a trusted one: nothing listens for logins.
[[ ! -L "$wants/sshd.service" ]] || fail "sshd is enabled on the guest"

grep -q 'hl.dispatch(hl.dsp.focus({ workspace = 21 }))' \
	"$out/airootfs/usr/share/vivac-guest/home/.config/hypr/hyprland.lua" || fail "the session does not open on desktop 21"

grep -q 'vivac guest' "$out/efiboot/loader/entries/01-archiso-linux.conf" || fail "UEFI entry not renamed"
grep -q 'vivac guest' "$out/syslinux/archiso_sys-linux.cfg" || fail "BIOS entry not renamed"

for script in vivac-guest-session vivac-guest-leave; do
	bash -n "$out/airootfs/usr/local/bin/$script" || fail "$script does not parse"
done
grep -q '^VIVAC_HOME_HOST=' "$out/airootfs/etc/vivac-guest.conf" || fail "no home host setting"

if grep -rIl -e 'tskey-' -e 'BEGIN .*PRIVATE KEY' "$out" >/dev/null; then
	fail "a credential is baked into the profile"
fi

# The home host is a build-time choice, never a hard-coded one.
GUEST_USB_BASE="$base" GUEST_USB_HOME_HOST=elsewhere bash "$tool" --assemble "$sandbox/second" >/dev/null
grep -qx 'VIVAC_HOME_HOST=elsewhere' "$sandbox/second/airootfs/etc/vivac-guest.conf" ||
	fail "GUEST_USB_HOME_HOST is ignored"

# Refuses to assemble over something that is already there.
if GUEST_USB_BASE="$base" bash "$tool" --assemble "$out" >/dev/null 2>&1; then
	fail "assembled over an existing directory"
fi
