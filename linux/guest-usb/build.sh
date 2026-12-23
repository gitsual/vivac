#!/usr/bin/env bash
set -Eeuo pipefail

# Builds the vivac guest image: a live system that boots a borrowed computer from a USB stick, loads itself into
# RAM, joins the tailnet without keeping any state, and streams the home computer.
#
#   build.sh --assemble DIR     write the archiso profile to DIR (no privilege, no network)
#   build.sh [--out DIR]        assemble and build the ISO with mkarchiso (asks for sudo)
#
# The profile is the stock archiso `releng` one plus what guest-usb/ adds, so it follows upstream boot fixes.
# GUEST_USB_BASE       base profile (default /usr/share/archiso/configs/releng)
# GUEST_USB_HOME_HOST  tailnet name of the home computer offered by default (default: asked at run time)

here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
base="${GUEST_USB_BASE:-/usr/share/archiso/configs/releng}"
home_host="${GUEST_USB_HOME_HOST:-}"

die() {
	printf '%s\n' "$1" >&2
	exit 1
}

assemble() {
	local out="$1" root wants unit perms
	[[ -d "$base" ]] || die "base profile not found: $base (install archiso)"
	[[ ! -e "$out" ]] || die "refusing to assemble over $out"
	mkdir -p "$(dirname -- "$out")"
	cp -a -- "$base" "$out"
	root="$out/airootfs"

	# NetworkManager owns the network; the base's networkd + iwd would fight it over the same links.
	wants="$root/etc/systemd/system/multi-user.target.wants"
	mkdir -p "$wants"
	rm -f -- "$wants/systemd-networkd.service" "$wants/iwd.service" \
		"$root/etc/systemd/system/network-online.target.wants/systemd-networkd-wait-online.service" \
		"$root/etc/systemd/system/sockets.target.wants/systemd-networkd.socket" \
		"$root/etc/systemd/system/dbus-org.freedesktop.network1.service"
	ln -sf /dev/null "$root/etc/systemd/system/systemd-networkd.service"
	ln -sf /dev/null "$root/etc/systemd/system/systemd-networkd.socket"

	# A borrowed network is not a trusted one: the base's login and provisioning services stay off.
	rm -f -- "$wants/sshd.service"
	rm -rf -- "$root/etc/systemd/system/cloud-init.target.wants"
	if [[ -d "$root/etc/systemd/network" ]]; then
		find "$root/etc/systemd/network" -mindepth 1 -delete
	fi

	cp -a -- "$here/overlay/airootfs/." "$root/"
	for unit in NetworkManager tailscaled bluetooth; do
		ln -sf "/usr/lib/systemd/system/$unit.service" "$wants/$unit.service"
	done
	printf 'VIVAC_HOME_HOST=%s\n' "$home_host" >"$root/etc/vivac-guest.conf"

	cat "$here/packages.add" >>"$out/packages.x86_64"
	LC_ALL=C sort -u -o "$out/packages.x86_64" "$out/packages.x86_64"

	perms='  ["/usr/local/bin/vivac-guest-session"]="0:0:755"\n  ["/usr/local/bin/vivac-guest-leave"]="0:0:755"\n  ["/etc/sudoers.d/vivac-guest"]="0:0:440"'
	sed -i \
		-e 's|^iso_name=.*|iso_name="vivac-guest"|' \
		-e 's|^iso_label=.*|iso_label="VIVAC_GUEST"|' \
		-e 's|^iso_publisher=.*|iso_publisher="vivac"|' \
		-e 's|^iso_application=.*|iso_application="vivac guest live system"|' \
		-e "s|^airootfs_image_tool_options=.*|airootfs_image_tool_options=('-comp' 'zstd' '-Xcompression-level' '15' '-b' '1M')|" \
		-e "s|^file_permissions=(\$|&\n$perms|" \
		"$out/profiledef.sh"

	local menus=() dir
	for dir in efiboot syslinux grub; do
		[[ -d "$out/$dir" ]] && menus+=("$out/$dir")
	done
	if ((${#menus[@]})); then
		find "${menus[@]}" -type f -print0 | xargs -0 -r sed -i 's/Arch Linux install medium/vivac guest/g'
	fi
	printf '%s\n' "$out"
}

case "${1:-}" in
--assemble)
	[[ -n "${2:-}" ]] || die "usage: build.sh --assemble DIR"
	assemble "$2"
	;;
'' | --out)
	out="${2:-$PWD/out}"
	work="$(mktemp -d "${TMPDIR:-/var/tmp}/vivac-guest-build.XXXXXX")"
	assemble "$work/profile" >/dev/null
	sudo mkarchiso -v -w "$work/work" -o "$out" "$work/profile"
	sudo rm -rf -- "$work"
	;;
*) die "usage: build.sh [--assemble DIR | --out DIR]" ;;
esac
