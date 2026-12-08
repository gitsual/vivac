#!/usr/bin/env python3
"""Generates the canvas artboards from the real VIVAC launcher measures (CampamentoScreen.kt, ScreenPage.kt, VoiceBar.kt)."""
import json, pathlib, sys

P = pathlib.Path(sys.argv[1])
W, H = 412, 915

HEAD = '''<!doctype html>
<html lang="es">
<head>
<meta charset="utf-8">
<title>{title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link href="https://fonts.googleapis.com/css2?family=Unbounded:wght@700;800&family=Space+Grotesk:wght@400;500;700&family=JetBrains+Mono:wght@400;500&display=swap" rel="stylesheet">
<style>
body{{margin:0;background:#18131B}}
a{{color:#F0A3A6}}a:hover{{color:#E1777D}}
button{{font:inherit;color:inherit;cursor:pointer}}
</style>
</helmet>
'''

# Wallpaper: the lamp's contour rings and its beam (Motifs.kt), centred on the lamp (366, 81).
RINGS = ''.join(
    f'<circle cx="366" cy="81" r="{r}" fill="none" stroke="#9A7F8C" stroke-opacity="{a}" stroke-width="1"/>'
    for r, a in [(70, .20), (135, .16), (215, .13), (310, .10), (420, .08), (545, .06), (690, .04)]
)
WALL = f'''  <svg aria-hidden="true" width="{W}" height="{H}" viewBox="0 0 {W} {H}" style="position: absolute; inset: 0; pointer-events: none">
    <defs><linearGradient id="beam" x1="366" y1="81" x2="215" y2="560" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#E1777D" stop-opacity="0.30"/><stop offset="1" stop-color="#E1777D" stop-opacity="0"/></linearGradient></defs>
    {RINGS}
    <path d="M358 96 L374 96 L262 575 L168 540 Z" fill="url(#beam)"/>
  </svg>
'''

GLYPH = 'width="16" height="16" viewBox="0 0 24 24" fill="none" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"'
HEADER = f'''  <div style="position: relative; height: 44px; padding-top: 8px; display: flex; align-items: center">
    <span style="font-family: Unbounded, sans-serif; font-weight: 700; font-size: 16px; line-height: 20px; letter-spacing: -0.02em; color: #E8D5AB; margin-right: 10px">21:59</span>
    <div style="flex: 1; min-width: 0; display: flex">
      <button type="button" aria-label="Avisos de WhatsApp, Avisos, Coche y 6 más" style="border: none; background: transparent; border-radius: 999px; padding: 8px 4px; display: flex; align-items: center; gap: 10px">
        <span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center"><svg {GLYPH} stroke="#7DBFA3"><path d="M3 21l1.6-4.7A8.5 8.5 0 1 1 8 19.6z"/></svg></span>
        <span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center"><svg {GLYPH} stroke="#E8D5AB"><path d="M6 8a6 6 0 1 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10.3 21a1.9 1.9 0 0 0 3.4 0"/></svg></span>
        <span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center"><svg {GLYPH} stroke="#7DBFA3"><path d="M5 17h14M5 17v2M19 17v2M4 13l2-6h12l2 6v4H4z"/></svg></span>
        <span style="font-family: 'JetBrains Mono', monospace; font-size: 11px; letter-spacing: 0.08em; color: #C0AD95">+6</span>
      </button>
    </div>
    <div role="img" aria-label="Tailscale, Wi-Fi fuerte, cobertura media, batería al 40 %" style="display: flex; align-items: center; gap: 10px; margin-right: 14px">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#E8D5AB" stroke-width="1.6" stroke-linecap="round" aria-hidden="true"><path d="M3 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0 M11 12h10 M17 12v3.5 M20.5 12v2.5"/></svg>
      <svg width="18" height="14" viewBox="0 0 18 14" fill="none" stroke-width="1.6" stroke-linecap="round" aria-hidden="true"><path d="M3.1 7.6a8.4 8.4 0 0 1 11.8 0" stroke="#E8D5AB"/><path d="M5.3 9.8a5.3 5.3 0 0 1 7.4 0" stroke="#E8D5AB"/><path d="M7.6 12a2 2 0 0 1 2.8 0" stroke="#E8D5AB"/><circle cx="9" cy="12.4" r="0.8" fill="#E8D5AB"/></svg>
      <svg width="16" height="14" viewBox="0 0 16 14" aria-hidden="true"><rect x="0" y="10.5" width="2.9" height="3.5" rx="1" fill="#E8D5AB"/><rect x="4.4" y="7" width="2.9" height="7" rx="1" fill="#E8D5AB"/><rect x="8.7" y="3.5" width="2.9" height="10.5" rx="1" fill="#9A7F8C"/><rect x="13" y="0" width="2.9" height="14" rx="1" fill="#9A7F8C"/></svg>
      <svg width="34" height="18" viewBox="0 0 34 18" fill="none" aria-hidden="true"><rect x="0.75" y="0.75" width="29.5" height="16.5" rx="4" stroke="#C0AD95" stroke-width="1.5"/><rect x="31" y="5.4" width="3" height="7.2" rx="1" fill="#C0AD95"/><rect x="3" y="3" width="10.6" height="12" rx="2" fill="#E8D5AB"/></svg>
    </div>
    <button type="button" aria-label="Ajustes del sistema" style="position: relative; width: 44px; height: 44px; flex: none; border: none; border-radius: 50%; background: transparent; padding: 0; display: flex; align-items: center; justify-content: center">
      <span aria-hidden="true" style="position: absolute; left: -4px; top: -4px; width: 50px; height: 50px; border-radius: 50%; border: 1px solid #F0A3A6"></span>
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#F0A3A6" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 8h10M18 8h2M4 16h2M10 16h10"/><circle cx="16" cy="8" r="2"/><circle cx="8" cy="16" r="2"/></svg>
    </button>
  </div>
'''

def dots(active, count=7):
    out = []
    for i in range(count):
        if i == active:
            out.append('<span style="width: 18px; height: 6px; border-radius: 3px; background: #E1777D"></span>')
        else:
            out.append('<span style="width: 6px; height: 6px; border-radius: 3px; background: #9A7F8C"></span>')
    return f'''  <div aria-hidden="true" style="position: relative; height: 6px; display: flex; justify-content: center; gap: 6px">{''.join(out)}</div>
'''

def tile(label, tone, icon):
    return f'''      <a href="#" style="text-decoration: none; display: flex; flex-direction: column; align-items: center; gap: 4px; color: #E8D5AB; font-size: 12px; line-height: 16px; border-radius: 12px">
        <span style="width: 56px; height: 56px; border-radius: 18.7px; background: #43363F; border: 1px solid #43363F; box-sizing: border-box; display: flex; align-items: center; justify-content: center"><svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="{tone}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{icon}</svg></span>{label}</a>
'''

DOCK = f'''  <div style="position: relative; padding: 10px 0 18px">
    <nav aria-label="Dock" style="border-radius: 28px; background: #2D1F2D; border: 1px solid #43363F; padding: 18px 8px; display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); justify-items: center">
{tile('Teléfono', '#7DBFA3', '<path d="M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2"/>')}{tile('Mensajes', '#C0AD95', '<path d="M4 5h16v11H9l-5 4z"/><path d="M8 9h8M8 12h5"/>')}{tile('Reloj', '#F4E9D0', '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>')}{tile('Cámara', '#7DBFA3', '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="4"/><path d="M12 3v5M12 16v5M3 12h5M16 12h5"/>')}{tile('Vanadium', '#C0AD95', '<circle cx="12" cy="12" r="9"/><path d="M15.5 8.5L13.4 13.4 8.5 15.5l2.1-4.9z"/>')}    </nav>
  </div>
'''

ROOT_OPEN = f'''<div {{ref}}style="position: relative; width: {W}px; height: {H}px; overflow: hidden; background: #18131B; color: #E8D5AB; font-family: 'Space Grotesk', system-ui, sans-serif; box-sizing: border-box; padding: 51px 24px 24px; display: flex; flex-direction: column; gap: 14px">
'''

def page(title, body, active_dot, script, props, ref=''):
    return (HEAD.format(title=title) + ROOT_OPEN.replace('{ref}', ref) + WALL + HEADER
            + body + dots(active_dot) + DOCK
            + '</div>\n</x-dc>\n'
            + f"<script type=\"text/x-dc\" data-dc-script data-props='{props}'>\n{script}</script>\n</body>\n</html>\n")

# ---------- −2: the computer's workspaces, native ----------
PILL_BASE = "height: 44px; border-radius: 12px; padding: 0; font-family: 'Space Grotesk', sans-serif; font-weight: 500; font-size: 13px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 3px; box-sizing: border-box; transition: transform 120ms ease-out"
MAIN_BODY = f'''  <section aria-label="Escritorios del ordenador" ref="{{{{areaRef}}}}" style="position: relative; flex: 1; min-height: 0; display: flex; flex-direction: column">
    <div style="height: 44px; display: flex; align-items: center; justify-content: space-between">
      <span style="font-family: 'JetBrains Mono', monospace; font-size: 12px; line-height: 16px; letter-spacing: 0.08em; text-transform: uppercase; color: {{{{headerColor}}}}">{{{{headerLabel}}}}</span>
      <button type="button" data-drop="swap" onClick="{{{{swap}}}}" aria-label="Ver los escritorios {{{{otherLabel}}}}" style="min-height: 44px; padding: 0 14px; border-radius: 14px; background: #43363F; border: 1px solid {{{{swapBorder}}}}; font-size: 12px; line-height: 16px; color: #E8D5AB">Ver {{{{otherLabel}}}}</button>
    </div>
    <div style="margin-top: 8px; display: grid; grid-template-columns: repeat(10, minmax(0, 1fr)); gap: 4px">
      <sc-for list="{{{{pills}}}}" as="p" hint-placeholder-count="10">
        <sc-if value="{{{{p.target}}}}" hint-placeholder-val="{{{{false}}}}">
          <button type="button" data-drop="{{{{p.id}}}}" aria-label="Soltar en el escritorio {{{{p.id}}}}" style="{PILL_BASE}; background: #362836; border: 2px solid #E1777D; color: #F0A3A6; transform: scale(1.12)">
            <span>{{{{p.id}}}}</span><span style="width: 4px; height: 4px; border-radius: 2px; background: #E1777D"></span>
          </button>
        </sc-if>
        <sc-if value="{{{{p.active}}}}" hint-placeholder-val="{{{{false}}}}">
          <button type="button" data-drop="{{{{p.id}}}}" onClick="{{{{p.pick}}}}" aria-label="Escritorio {{{{p.id}}}}, abierto" aria-current="true" style="{PILL_BASE}; background: #E1777D; border: 1px solid #E1777D; color: #2D1F2D">
            <span>{{{{p.id}}}}</span><span style="width: 4px; height: 4px; border-radius: 2px; background: {{{{p.dotOnActive}}}}"></span>
          </button>
        </sc-if>
        <sc-if value="{{{{p.idle}}}}" hint-placeholder-val="{{{{true}}}}">
          <button type="button" data-drop="{{{{p.id}}}}" onClick="{{{{p.pick}}}}" aria-label="Escritorio {{{{p.id}}}}" style="{PILL_BASE}; background: #43363F; border: 1px solid #43363F; color: {{{{p.text}}}}">
            <span>{{{{p.id}}}}</span><span style="width: 4px; height: 4px; border-radius: 2px; background: {{{{p.dot}}}}"></span>
          </button>
        </sc-if>
      </sc-for>
    </div>
    <div style="margin-top: 14px; flex: 1; min-height: 0; display: flex; flex-direction: column; gap: 10px">
      <sc-for list="{{{{wins}}}}" as="w" hint-placeholder-count="1">
        <article aria-label="{{{{w.title}}}}" style="flex: 1; min-height: 0; display: flex; flex-direction: column; gap: 8px; padding: 8px; border-radius: 28px; background: #2D1F2D; border: 1px solid #43363F; opacity: {{{{w.opacity}}}}">
          <div style="min-height: 52px; display: flex; align-items: center; gap: 10px">
            <span aria-hidden="true" style="width: 40px; height: 40px; flex: none; border-radius: 13px; background: #43363F; display: flex; align-items: center; justify-content: center">
              <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="{{{{w.tone}}}}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 7l5 5-5 5M12 18h7"/></svg>
            </span>
            <span style="flex: 1; min-width: 0; display: flex; flex-direction: column">
              <span style="font-size: 14px; line-height: 20px; font-weight: 500; color: #E8D5AB; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{{{{w.title}}}}</span>
              <span style="font-family: 'JetBrains Mono', monospace; font-size: 12px; line-height: 16px; color: #C0AD95">{{{{w.app}}}}</span>
            </span>
            <button type="button" onPointerDown="{{{{w.grab}}}}" onPointerMove="{{{{dragMove}}}}" onPointerUp="{{{{dragEnd}}}}" onPointerCancel="{{{{dragCancel}}}}" aria-label="Llevar {{{{w.title}}}} a otro escritorio" style="width: 52px; height: 52px; flex: none; border-radius: 14px; background: #43363F; border: 1px solid #9A7F8C; padding: 0; display: flex; align-items: center; justify-content: center; touch-action: none; cursor: grab">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="#C0AD95" aria-hidden="true"><circle cx="9" cy="6" r="1.6"/><circle cx="15" cy="6" r="1.6"/><circle cx="9" cy="12" r="1.6"/><circle cx="15" cy="12" r="1.6"/><circle cx="9" cy="18" r="1.6"/><circle cx="15" cy="18" r="1.6"/></svg>
            </button>
            <button type="button" onClick="{{{{w.close}}}}" aria-label="Cerrar {{{{w.title}}}}" style="width: 44px; height: 52px; flex: none; border: none; border-radius: 14px; background: transparent; padding: 0; display: flex; align-items: center; justify-content: center">
              <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="#C0AD95" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>
            </button>
          </div>
          <div style="flex: 1; min-height: 0; border-radius: 20px; background: #18131B; padding: 12px; font-family: 'JetBrains Mono', monospace; font-size: 12px; line-height: 16px; color: #E8D5AB; overflow: hidden">
            <sc-for list="{{{{w.lines}}}}" as="l" hint-placeholder-count="1">
              <div style="white-space: pre-wrap"><span style="color: #F0A3A6">{{{{l.prompt}}}}</span>{{{{l.text}}}}<span aria-hidden="true" style="display: inline-block; width: 7px; height: 14px; background: #E8D5AB; vertical-align: -2px"></span></div>
            </sc-for>
          </div>
        </article>
      </sc-for>
      <sc-if value="{{{{empty}}}}" hint-placeholder-val="{{{{false}}}}">
        <div style="flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 6px; text-align: center; padding: 24px">
          <span style="font-family: Unbounded, sans-serif; font-weight: 700; font-size: 15px; line-height: 20px; color: #E8D5AB">Escritorio {{{{ws}}}} vacío</span>
          <span style="font-size: 13px; line-height: 20px; color: #C0AD95">Lo que abras en él en el ordenador sale aquí.</span>
        </div>
      </sc-if>
    </div>
    <sc-if value="{{{{dragging}}}}" hint-placeholder-val="{{{{false}}}}">
      <div aria-hidden="true" style="position: absolute; left: {{{{ghostX}}}}px; top: {{{{ghostY}}}}px; z-index: 5; pointer-events: none; width: 168px; height: 56px; box-sizing: border-box; padding: 0 14px; border-radius: 20px; background: #362836; border: 1.5px solid #E1777D; opacity: 0.92; display: flex; align-items: center; justify-content: center">
        <span style="font-size: 13px; line-height: 20px; color: #E8D5AB; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{{{{dragTitle}}}}</span>
      </div>
    </sc-if>
  </section>
'''

MAIN_JS = r'''class Component extends DCLogic {
  state = { ws: null, closed: {}, moves: {}, drag: null, hover: null };
  areaRef = (el) => { this.area = el; };
  windows() {
    const claude = (title) => ({ app: 'kitty · Claude Code', title, tone: '#F0A3A6', lines: [{ prompt: '> ', text: '' }] });
    const shell = (title, cwd) => ({ app: 'kitty', title, tone: '#7DBFA3', lines: [{ prompt: 'lorty@arch ' + cwd + ' $ ', text: '' }] });
    const map = {
      1: [claude('Panel móvil integrado en Vivac')],
      2: [claude('Horma 0.5.0 pruebas y publicación')],
      3: [claude('Diseño de escritorios nativos para Vivac')],
      4: [claude('Claude Code')],
      10: [{ app: 'vivac-update', title: 'kitten', tone: '#8FBFCA', lines: [{ prompt: '', text: 'vivac-update ' }] }],
      11: [shell('~', '~')]
    };
    if ((this.props.example ?? 'real') === 'two') map[11] = [shell('~', '~'), shell('~/m2/hipurbia-os', '~/m2/hipurbia-os')];
    return map;
  }
  placed() {
    const map = this.windows();
    const out = {};
    Object.keys(map).forEach((k) => map[k].forEach((w, i) => {
      const key = k + ':' + i;
      if (this.state.closed[key]) return;
      const at = this.state.moves[key] ?? Number(k);
      (out[at] = out[at] || []).push({ ...w, key });
    }));
    return out;
  }
  point(e) {
    const r = this.area.getBoundingClientRect();
    const s = r.width / this.area.offsetWidth || 1;
    return { x: (e.clientX - r.left) / s, y: (e.clientY - r.top) / s };
  }
  dropAt(e) {
    const el = document.elementFromPoint(e.clientX, e.clientY);
    const t = el && el.closest('[data-drop]');
    return t ? t.getAttribute('data-drop') : null;
  }
  currentWs() { return this.state.ws ?? this.props.startWs ?? 11; }
  end(drop) {
    const d = this.state.drag;
    const h = this.state.hover;
    const n = Number(h);
    const patch = { drag: null, hover: null, ws: d ? d.from : this.state.ws };
    if (drop && d && h && h !== 'swap' && (this.state.moves[d.key] ?? Number(d.key.split(':')[0])) !== n) {
      patch.moves = { ...this.state.moves, [d.key]: n };
    }
    this.setState(patch);
  }
  renderVals() {
    const ws = this.currentWs();
    const low = ws <= 10;
    const placed = this.placed();
    const live = (id) => placed[id] || [];
    const drag = this.state.drag;
    const hover = this.state.hover;
    const base = low ? 1 : 11;
    const pills = Array.from({ length: 10 }, (_, i) => {
      const id = base + i;
      const occupied = live(id).length > 0;
      const target = !!drag && hover === String(id);
      const active = id === ws && !target;
      return {
        id, target, active, idle: !active && !target,
        text: occupied ? '#E8D5AB' : '#C0AD95',
        dot: occupied ? '#E1777D' : 'transparent',
        dotOnActive: occupied ? '#2D1F2D' : 'transparent',
        pick: () => this.setState({ ws: id })
      };
    });
    const wins = live(ws).map((w) => ({
      ...w,
      opacity: drag && drag.key === w.key ? 0.3 : 1,
      close: () => this.setState({ closed: { ...this.state.closed, [w.key]: true } }),
      grab: (e) => {
        if (e.currentTarget.setPointerCapture) e.currentTarget.setPointerCapture(e.pointerId);
        const p = this.point(e);
        this.setState({ drag: { key: w.key, title: w.title, from: ws, x: p.x, y: p.y }, hover: null });
      }
    }));
    return {
      ws, pills, wins, empty: wins.length === 0,
      areaRef: this.areaRef,
      otherLabel: low ? '11–20' : '1–10',
      headerLabel: drag ? 'Suelta en un escritorio' : 'Ordenador · ' + (low ? '1–10' : '11–20'),
      headerColor: drag ? '#F0A3A6' : '#C0AD95',
      swapBorder: drag && hover === 'swap' ? '#E1777D' : '#9A7F8C',
      dragging: !!drag,
      dragTitle: drag ? drag.title : '',
      ghostX: drag ? drag.x - 84 : 0,
      ghostY: drag ? drag.y - 28 : 0,
      swap: () => this.setState({ ws: low ? ws + 10 : ws - 10 }),
      dragMove: (e) => {
        const d = this.state.drag;
        if (!d) return;
        const p = this.point(e);
        const h = this.dropAt(e);
        const patch = { drag: { ...d, x: p.x, y: p.y }, hover: h };
        if (h === 'swap' && this.state.hover !== 'swap') {
          const cur = this.currentWs();
          patch.ws = cur <= 10 ? cur + 10 : cur - 10;
        }
        this.setState(patch);
      },
      dragEnd: () => this.end(true),
      dragCancel: () => this.end(false)
    };
  }
}
'''

(P / 'Main.dc.html').write_text(page(
    'Página −2: escritorios del ordenador', MAIN_BODY, 0, MAIN_JS,
    '{"startWs":{"editor":"int","default":11,"min":1,"max":20},"example":{"editor":"enum","default":"real","options":["real","two"]},"$preview":{"width":412,"height":915}}'))

# ---------- −1: the computer's screen (ScreenPage.kt as it is now) ----------
def toggle(key, label, full):
    return f"""        <button type="button" role="switch" aria-checked="{{{{{key}On}}}}" aria-label="{full}" onClick="{{{{toggle_{key}}}}}" style="flex: 1; min-width: 0; height: 40px; border: none; border-radius: 12px; background: transparent; padding: 0 8px; display: flex; align-items: center; justify-content: space-between; gap: 8px">
          <span style="font-size: 13px; line-height: 16px; color: #E8D5AB; white-space: nowrap">{label}</span>
          <span aria-hidden="true" style="width: 36px; height: 22px; flex: none; box-sizing: border-box; border-radius: 11px; background: {{{{{key}Track}}}}; border: 1.5px solid {{{{{key}Edge}}}}; display: flex; align-items: center; justify-content: {{{{{key}Side}}}}; padding: 0 3px"><span style="width: {{{{{key}Thumb}}}}px; height: {{{{{key}Thumb}}}}px; border-radius: 50%; background: {{{{{key}Knob}}}}"></span></span>
        </button>
"""

def key(label):
    return f'<button type="button" style="flex: 1; min-width: 0; height: 44px; border-radius: 12px; background: #43363F; border: 1px solid #9A7F8C; font-size: 12px; line-height: 16px; color: #E8D5AB; padding: 0">{label}</button>'

SCREEN_BODY = f"""  <section aria-label="Pantalla del ordenador" style="position: relative; flex: 1; min-height: 0">
    <div ref="{{{{padRef}}}}" onPointerDown="{{{{touch}}}}" aria-label="Pantalla del ordenador: toca para mover el puntero y pulsar" role="application" style="position: absolute; inset: 0; touch-action: none; display: flex; align-items: center">
      <div style="position: relative; width: 100%; height: 170px; background: #0B090C; display: flex; flex-direction: column; opacity: {{{{pictureOpacity}}}}">
        <div style="height: 9px; background: #23324A; display: flex; align-items: center; gap: 6px; padding: 0 4px; font-family: 'JetBrains Mono', monospace; font-size: 5px; color: #E8D5AB">
          <span>11 12 13 14 15 16 17 18 19 20</span><span style="margin-left: auto">21:59 mar 08 dic</span>
        </div>
        <div style="height: 1px; background: #C8A23A"></div>
        <div style="flex: 1; margin: 4px; border: 1px solid #9A4A63; border-radius: 3px; padding: 4px 6px; font-family: 'JetBrains Mono', monospace; font-size: 6px; color: #C0AD95">lorty@arch ~ $ ▌</div>
      </div>
      <svg aria-hidden="true" width="12" height="16" viewBox="0 0 12 16" style="position: absolute; left: {{{{cursorX}}}}px; top: {{{{cursorY}}}}px; pointer-events: none"><path d="M1 1v12l3.2-3 2.3 5 2-1-2.2-4.8H10z" fill="#F4E9D0" stroke="#18131B" stroke-width="1"/></svg>
    </div>
    <div style="position: absolute; left: 0; right: 0; top: 4px; height: 40px; box-sizing: border-box; padding: 0 2px 0 8px; border-radius: 14px; background: rgba(24,19,27,0.7); display: flex; align-items: center; gap: 2px">
      <span role="status" aria-label="Conectado por {{{{route}}}}" style="flex: none; padding: 1px 7px; border-radius: 8px; border: 1px solid #55A185; font-family: 'JetBrains Mono', monospace; font-size: 11px; line-height: 16px; letter-spacing: 0.08em; color: #CFEBDD">{{{{route}}}}</span>
{toggle('screen', 'Pantalla', 'Pantalla del móvil')}        <span aria-hidden="true" style="width: 1px; height: 20px; background: #43363F; flex: none"></span>
{toggle('link', 'Ordenador', 'Conexión con el ordenador')}    </div>
    <div style="position: absolute; right: 0; bottom: 4px; left: 0; display: flex; flex-direction: column; align-items: flex-end; gap: 6px; pointer-events: none">
      <sc-if value="{{{{controls}}}}" hint-placeholder-val="{{{{false}}}}">
        <div style="pointer-events: auto; width: 100%; box-sizing: border-box; padding: 6px; border-radius: 14px; background: rgba(24,19,27,0.9); display: flex; flex-direction: column; gap: 6px">
          <div style="display: flex; gap: 6px; align-items: center">
            <button type="button" onClick="{{{{record}}}}" style="flex: 1; min-width: 0; height: 44px; border-radius: 12px; border: 1px solid {{{{recordEdge}}}}; background: {{{{recordBg}}}}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 12px; line-height: 16px; color: {{{{recordText}}}}; padding: 0">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/></svg>{{{{recordLabel}}}}
            </button>
            <button type="button" onClick="{{{{discard}}}}" style="flex: none; height: 44px; padding: 0 12px; border-radius: 12px; border: 1px solid #9A7F8C; background: #43363F; font-size: 12px; line-height: 16px; color: {{{{discardText}}}}">Descartar</button>
          </div>
          <div style="display: flex; gap: 6px">
            {key('Intro')}{key('Borrar')}{key('Esc')}{key('Tab')}
          </div>
        </div>
      </sc-if>
      <button type="button" onClick="{{{{toggleControls}}}}" aria-expanded="{{{{controlsOpen}}}}" style="pointer-events: auto; height: 44px; padding: 0 12px; border: none; border-radius: 12px; background: rgba(24,19,27,0.7); font-size: 12px; line-height: 16px; color: #F0A3A6">⌨ Voz y teclas</button>
    </div>
  </section>
"""

SCREEN_JS = r"""class Component extends DCLogic {
  state = { screen: true, link: true, recording: false, controls: false, cx: 120, cy: 290 };
  padRef = (el) => { this.pad = el; };
  renderVals() {
    const { screen, link, recording, controls } = this.state;
    const look = (on) => ({ track: on ? '#E1777D' : '#43363F', edge: on ? '#E1777D' : '#9A7F8C', side: on ? 'flex-end' : 'flex-start', thumb: on ? 16 : 10, knob: on ? '#2D1F2D' : '#9A7F8C' });
    const s = look(screen);
    const l = look(link);
    return {
      screenOn: screen ? 'true' : 'false', linkOn: link ? 'true' : 'false',
      screenTrack: s.track, screenEdge: s.edge, screenSide: s.side, screenThumb: s.thumb, screenKnob: s.knob,
      linkTrack: l.track, linkEdge: l.edge, linkSide: l.side, linkThumb: l.thumb, linkKnob: l.knob,
      toggle_screen: () => this.setState({ screen: !screen }),
      toggle_link: () => this.setState({ link: !link }),
      pictureOpacity: screen && link ? 1 : 0.3,
      route: 'USB',
      padRef: this.padRef,
      cursorX: this.state.cx, cursorY: this.state.cy,
      touch: (e) => {
        if (!this.pad) return;
        const r = this.pad.getBoundingClientRect();
        const k = r.width / this.pad.offsetWidth || 1;
        const h = this.pad.offsetHeight;
        const y = Math.max(h / 2 - 85, Math.min(h / 2 + 80, (e.clientY - r.top) / k));
        this.setState({ cx: Math.max(0, Math.min(this.pad.offsetWidth - 12, (e.clientX - r.left) / k)), cy: y });
      },
      controls, controlsOpen: controls ? 'true' : 'false',
      toggleControls: () => this.setState({ controls: !controls }),
      record: () => this.setState({ recording: !recording }),
      discard: () => this.setState({ recording: false }),
      discardText: recording ? '#E8D5AB' : '#9A7F8C',
      recordLabel: recording ? 'Enviar' : 'Grabar',
      recordBg: recording ? '#E1777D' : '#43363F',
      recordEdge: recording ? '#E1777D' : '#9A7F8C',
      recordText: recording ? '#2D1F2D' : '#E8D5AB'
    };
  }
}
"""

(P / 'Menos1.dc.html').write_text(page(
    'Página −1: pantalla del ordenador', SCREEN_BODY, 1, SCREEN_JS, '{"$preview":{"width":412,"height":915}}'))

# ---------- variants that mount the −2 page ----------
def variant(name, title, attrs):
    (P / f'{name}.dc.html').write_text(HEAD.format(title=title) + f'''<div style="width: {W}px; height: {H}px; background: #18131B">
<dc-import name="Main" {attrs} hint-size="{W}px,{H}px"></dc-import>
</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{{"$preview":{{"width":{W},"height":{H}}}}}'>
class Component extends DCLogic {{
  renderVals() {{ return {{}}; }}
}}
</script>
</body>
</html>
''')

variant('DosVentanas', 'Dos ventanas en el escritorio 11', 'start-ws="{{ 11 }}" example="two"')
variant('Rango1a10', 'Escritorios 1 a 10', 'start-ws="{{ 3 }}" example="real"')
variant('Vacio', 'Escritorio vacío', 'start-ws="{{ 12 }}" example="real"')

c = json.loads((P / 'canvas.json').read_text())
layout = [('Main.dc.html', 0, '−2 · Escritorios del ordenador (11 real)'), ('Menos1.dc.html', 492, '−1 · Pantalla del ordenador'),
          ('DosVentanas.dc.html', 1064, '−2 · Dos ventanas en el 11 (ejemplo)'), ('Rango1a10.dc.html', 1556, '−2 · Cambiado a 1–10'),
          ('Vacio.dc.html', 2048, '−2 · Escritorio vacío')]
for name, x, title in layout:
    c['boards'][name] = {**c['boards'].get(name, {}), 'x': x, 'y': 0, 'w': W, 'h': H, 'title': title, 'is_interactive': True, 'radius': 36}
c['order'] = [n for n, _, _ in layout]
c['notes']['updates'] = {'x': 492, 'y': 1000, 'w': 412, 'fill': 'teal',
    'text': 'Actualizar desde el ordenador: sin interruptor, siempre activo. Móvil y ordenador se hablan por la ruta que haya (USB, Wi‑Fi o Tailscale) y la actualización de VIVAC llega aunque no haya cable. Solo «Conexión con el ordenador» apagada lo corta todo.'}
c['notes']['header'] = {'x': 0, 'y': 1000, 'w': 412, 'fill': 'yellow' if False else 'orange',
    'text': 'Cabecera como en el código actual: hora a la izquierda del todo, luego los avisos, y a la derecha la llave de Tailscale, el wifi, la cobertura, la batería y la linterna de VIVAC.'}
(P / 'canvas.json').write_text(json.dumps(c, ensure_ascii=False))
print('ok')
