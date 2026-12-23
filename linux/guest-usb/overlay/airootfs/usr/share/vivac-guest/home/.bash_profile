# tty1 goes straight into the desktop; any other console stays a plain shell.
if [[ -z "${WAYLAND_DISPLAY:-}" && "${XDG_VTNR:-}" == 1 ]]; then
	if command -v start-hyprland >/dev/null; then
		exec start-hyprland
	fi
	exec Hyprland
fi
