#!/usr/bin/env bash
set -Eeuo pipefail
# vivac-panel network, without a screen: nmcli is a fake. Wi-Fi lists dedupe by
# SSID (strongest wins, the one in use first), a secured unknown network needs
# a password, the dual-adapter setup is read from wifi-dual.conf, the primary
# is the lower route metric, and the Waybar line says what carries traffic.
repo_root="${REPO_ROOT:-$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd -P)}"
fail() { printf '%s\n' "$1" >&2; exit 1; }
sandbox="$(mktemp -d "${TMPDIR:-/tmp}/vivac-net.XXXXXX")"
trap 'rm -rf -- "$sandbox"' EXIT
mkdir -p "$sandbox/bin"
export PATH="$sandbox/bin:$PATH" VIVAC_LANG=en VIVAC_NMCLI="$sandbox/bin/nmcli" SANDBOX="$sandbox"
cat >"$sandbox/wifi-dual.conf" <<'C'
INT_DEV=wlp5s0
INT_CON=casa-int
ALFA_DEV=wlu4
ALFA_CON=casa-alfa
C
export VIVAC_WIFI_DUAL_CONF="$sandbox/wifi-dual.conf"
cat >"$sandbox/bin/nmcli" <<'FAKE'
#!/usr/bin/env bash
echo "$*" >>"$SANDBOX/calls"
case "$*" in
"-t -f DEVICE,TYPE,STATE,CONNECTION device status")
 printf 'wlu4:wifi:connected:casa-alfa\nenp1:ethernet:connected:cable\nwlp5s0:wifi:unavailable:\nlo:loopback:connected (externally):lo\n' ;;
"-t -f IN-USE,SSID,SECURITY,SIGNAL,CHAN,FREQ device wifi list ifname wlu4 --rescan no")
 printf ' :Library:WPA2:56:6:2437 MHz\n*:casa:WPA2:80:48:5240 MHz\n :casa:WPA2:60:6:2437 MHz\n :Open:--:30:1:2412 MHz\n :Library:WPA2:40:11:2462 MHz\n' ;;
"-t -f IN-USE,SSID,SECURITY,SIGNAL,CHAN,FREQ device wifi list ifname wlu4 --rescan yes")
 printf '*:casa:WPA2:80:48:5240 MHz\n :Library:WPA2:56:6:2437 MHz\n :Open:--:30:1:2412 MHz\n :Neighbour:WPA2:44:11:2462 MHz\n' ;;
"-t -f UUID,TYPE,DEVICE connection show") printf 'casa-uuid:802-11-wireless:wlu4\nlibrary-uuid:802-11-wireless:\n' ;;
"-g connection.interface-name,802-11-wireless.ssid,connection.autoconnect-priority connection show uuid casa-uuid") printf 'wlu4\ncasa\n100\n' ;;
"-g connection.interface-name,802-11-wireless.ssid,connection.autoconnect-priority connection show uuid library-uuid") printf '\nLibrary\n0\n' ;;
"-g ipv4.route-metric connection show casa-alfa") echo 600 ;;
"-g ipv4.route-metric connection show casa-int") echo 700 ;;
"-g GENERAL.STATE device show wlu4") echo "100 (connected)" ;;
"-g GENERAL.STATE device show wlp5s0") echo "20 (unavailable)" ;;
"-t -f IN-USE,SIGNAL device wifi list ifname wlu4 --rescan no") printf '*:80\n :60\n' ;;
"-g IP4.ADDRESS device show wlu4") echo 192.168.1.5/24 ;;
"-g IP4.ADDRESS device show enp1") echo 192.168.1.9/24 ;;
"-g GENERAL.STATE device show enp1") echo "100 (connected)" ;;
"-g WIFI-PROPERTIES.ENABLED general")  ;;
"radio wifi") echo enabled ;;
*) : ;;
esac
FAKE
chmod +x "$sandbox/bin/nmcli"
py() { /usr/bin/python3 -I -c "import sys; sys.path.insert(0,'$repo_root/lib'); $1"; }

out="$(py 'from vivacpanel import network as n; [print(x.ssid,x.signal,x.security,x.in_use,x.known) for x in n.networks("wlu4")]')"
[[ "$(sed -n 1p <<<"$out")" == "casa 80 WPA2 True True" ]] || fail "in-use network first, strongest: $out"
[[ "$(wc -l <<<"$out")" -eq 3 ]] || fail "dedupe by SSID: $out"
rg -q '^Library 56 WPA2 False True$' <<<"$out" || fail "known profile flagged: $out"
rg -q '^Open 30 None False False$' <<<"$out" || fail "open network has no security: $out"

py 'from vivacpanel import network as n; print(n.needs_password(n.Network("x",50,"WPA2",False,False)), n.needs_password(n.Network("x",50,"",False,False)), n.needs_password(n.Network("x",50,"WPA2",False,True)))' | rg -q '^True False False$' || fail "password rule"

out="$(py 'from vivacpanel import network as n; d=n.dual(); print(d.primary,[(a.label,a.state) for a in d.adapters])')"
[[ "$out" == "alfa [('int', 'unavailable'), ('alfa', 'connected')]" ]] || fail "dual: $out"

: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.connect("Library","wlu4","pw")'
rg -q 'connection modify uuid library-uuid 802-11-wireless-security.psk pw 802-11-wireless-security.psk-flags 0 connection.autoconnect yes' "$sandbox/calls" || fail "save replacement password: $(<"$sandbox/calls")"
rg -q 'connection up uuid library-uuid ifname wlu4' "$sandbox/calls" || fail "activate matching profile: $(<"$sandbox/calls")"
: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.set_primary("int")'
rg -q 'connection modify casa-int ipv4.route-metric 600' "$sandbox/calls" || fail "primary int"
rg -q 'connection modify casa-alfa ipv4.route-metric 700' "$sandbox/calls" || fail "backup alfa"
: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.forget("Library")'
rg -q 'connection delete id Library' "$sandbox/calls" || fail "forget"

# The signal map: one dot per network, nearer the centre the stronger it is,
# always inside the drawing, and in the same place every time it is drawn.
out="$(py 'import math; from vivacpanel import network as n; m=n.signal_map(n.networks("wlu4")); print([(d.ssid,d.in_use,round(math.hypot(d.x-m.cx,d.y-m.cy)*2)/2) for d in m.dots]); print(all(8<=d.x<=m.w-8 and 6<=d.y<m.cy for d in m.dots), (m.w,m.h), m.rings)')"
[[ "$(sed -n 1p <<<"$out")" == "[('casa', True, 40.0), ('Library', False, 58.0), ('Open', False, 77.5)]" ]] || fail "map distances: $out"
[[ "$(sed -n 2p <<<"$out")" == "True (396, 88) (40, 70, 100)" ]] || fail "map bounds: $out"
out="$(py 'from vivacpanel import network as n; d=n.signal_map([n.Network("casa",80,"WPA2",True,True)]).dots[0]; print(d.x,d.y)')"
[[ "$out" == "161.4 67.9" ]] || fail "map dot moved (Windows draws it in the same place): $out"
py 'from vivacpanel import network as n; print(len(n.signal_map([n.Network("n%d"%i,50,"",False,False) for i in range(30)]).dots))' | rg -q '^12$' || fail "map keeps the twelve strongest"

# The rest of the networks: NetworkManager does not scan on its own while it
# is connected, so its cached list ages down to the network in use. Asked to,
# the list waits for a real scan (about twelve seconds on a USB adapter); the
# panel asks when it opens, at most once a minute, and on F5.
: >"$sandbox/calls"
out="$(py 'from vivacpanel import network as n; print([x.ssid for x in n.networks("wlu4", rescan=True)])')"
[[ "$out" == "['casa', 'Library', 'Neighbour', 'Open']" ]] || fail "scanned list: $out"
rg -q 'device wifi list ifname wlu4 --rescan yes' "$sandbox/calls" || fail "a scan was not asked for: $(<"$sandbox/calls")"
export XDG_RUNTIME_DIR="$sandbox/run"
mkdir -p "$XDG_RUNTIME_DIR"
out="$(py 'from vivacpanel import network as n; a=n.scan_due(1000.0); n.scan_done(1000.0); print(a, n.scan_due(1030.0), n.scan_due(1061.0))')"
[[ "$out" == "True False True" ]] || fail "scan at most once a minute: $out"

# The map enlarged, to work from it: the same dial 1.9 times the size, every
# dot still inside, more of them, and a press finds the dot under it.
out="$(py 'import math; from vivacpanel import network as n; m=n.signal_map(n.networks("wlu4"), big=True); print([(d.ssid,round(math.hypot(d.x-m.cx,d.y-m.cy)*2)/2) for d in m.dots]); print(all(8<=d.x<=m.w-8 and 6<=d.y<m.cy for d in m.dots), (m.w,m.h), m.rings)')"
[[ "$(sed -n 1p <<<"$out")" == "[('casa', 76.0), ('Library', 110.0), ('Open', 147.5)]" ]] || fail "big map distances: $out"
[[ "$(sed -n 2p <<<"$out")" == "True (396, 206) (76, 133, 190)" ]] || fail "big map bounds: $out"
py 'from vivacpanel import network as n; print(len(n.signal_map([n.Network("n%d"%i,50,"",False,False) for i in range(60)], big=True).dots))' | rg -q '^30$' || fail "big map keeps the thirty strongest"
out="$(py 'from vivacpanel import network as n; m=n.signal_map(n.networks("wlu4"), big=True); d=m.dots[1]; a=n.dot_at(m, d.x+5, d.y-4); b=n.dot_at(m, m.cx, 8.0); print(a.ssid if a else None, b)')"
[[ "$out" == "Library None" ]] || fail "dot under a press: $out"

# Names on the enlarged map never sit on one another or on a dot: a name goes to the
# right of its dot, to the left when that is taken or off the map, and is
# left to the tooltip when neither is free. Neighbours crowd at full signal.
out="$(py 'from vivacpanel import network as n; nets=[n.Network("net-%02d"%i,100-i%3,"",i==0,False) for i in range(20)]; m=n.signal_map(nets, big=True); spots=n.name_spots(m, lambda t: 6*len(t)); boxes=[(x,y-9,x+6*len(t),y+3) for d,t,x,y in spots if not d.in_use]; clash=[(a,b) for i,a in enumerate(boxes) for b in boxes[i+1:]+[(d.x-6,d.y-6,d.x+6,d.y+6) for d in m.dots] if a[0]<b[2] and b[0]<a[2] and a[1]<b[3] and b[1]<a[3]]; print(len(clash), spots[0][0].in_use, 1<=len(spots)<=10, all(b[0]>=4 and b[2]<=m.w-4 for b in boxes))')"
[[ "$out" == "0 True True True" ]] || fail "names on the big map overlap or leave it: $out"
out="$(py 'from vivacpanel import network as n; m=n.signal_map([n.Network("a-very-long-network-name-indeed",50,"",False,False)], big=True); print(n.name_spots(m, lambda t: 6*len(t))[0][1])')"
[[ "$out" == "a-very-long-netwo…" ]] || fail "a long name is cut: $out"

# Speed: every nmcli is ~100 ms of start-up, so the panel reads each thing
# once, keeps it, and reads again only when told to (live); the bar and
# anything else that does not ask for it still reads live every time.
count() { wc -l <"$sandbox/calls"; }
: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.devices(); n.devices()'
[[ "$(count)" -eq 2 ]] || fail "without keeping, every read is live: $(count)"
: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.KEEP=30; n.prefetch(); import os; a=os.path.getsize(os.environ["SANDBOX"]+"/calls"); d=n.devices(); n.dual(); n.dual(); n.radio_on(); n.networks("wlu4"); n._ip("wlu4"); assert os.path.getsize(os.environ["SANDBOX"]+"/calls")==a, "the panel read again what prefetch had read"; n.prefetch(live=True); assert os.path.getsize(os.environ["SANDBOX"]+"/calls")>a, "a live prefetch reads again"'
[[ "$(sort "$sandbox/calls" | uniq -d | wc -l)" -gt 0 ]] || fail "live prefetch did not repeat the reads"
: >"$sandbox/calls"
py 'from vivacpanel import network as n; n.KEEP=30; n.prefetch()'
[[ "$(sort "$sandbox/calls" | uniq -d | wc -l)" -eq 0 ]] || fail "one prefetch asked nmcli the same thing twice: $(sort "$sandbox/calls" | uniq -d)"

line="$(/usr/bin/python3 -I -c "import sys; sys.path.insert(0,'$repo_root/lib'); from vivacpanel import network as n; n.waybar([])")"
py 'import json,sys' && /usr/bin/python3 -c 'import json,sys; d=json.loads(sys.argv[1]); assert d["class"]=="wifi" and "casa" in d["tooltip"], d' "$line" || fail "waybar line: $line"
echo ok
