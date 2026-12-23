-- vivac guest: desktops 21-30 belong to this machine.
hl.monitor({ output = "", mode = "preferred", position = "auto", scale = "1" })

local session = "kitty --class vivac-guest -e vivac-guest-session"

hl.on("hyprland.start", function()
	hl.dispatch(hl.dsp.focus({ workspace = 21 }))
	hl.exec_cmd(session)
end)

hl.config({
	input = { kb_layout = "es", follow_mouse = 1 },
	general = { gaps_in = 4, gaps_out = 8, border_size = 2 },
	misc = { disable_hyprland_logo = true, force_default_wallpaper = 0 },
})

hl.bind("SUPER + Return", hl.dsp.exec_cmd("kitty"))
hl.bind("SUPER + G", hl.dsp.exec_cmd(session))
hl.bind("SUPER + Q", hl.dsp.window.close())
hl.bind("SUPER + F", hl.dsp.window.fullscreen())
hl.bind("SUPER + SHIFT + E", hl.dsp.exec_cmd("vivac-guest-leave"))

-- SUPER + 1..0 reach desktops 21..30.
for key = 1, 10 do
	hl.bind("SUPER + " .. (key % 10), hl.dsp.focus({ workspace = 20 + key }))
	hl.bind("SUPER + SHIFT + " .. (key % 10), hl.dsp.window.move({ workspace = 20 + key }))
end
