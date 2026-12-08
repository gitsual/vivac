// Which of a workspace's windows the strip shows. A background app (a torrent
// client, say) is no reason to light a workspace, so a window whose process
// the catalogue lists under "hidden" (workspace-icons.json, lower-case
// process names) gets no glyph and is not counted: a workspace holding
// nothing else reads empty. The window itself is untouched; only the strip
// leaves it out. Kept apart from bar.js so Node can test it without Zebar.
export function stripWindows(windows, hidden) {
  const names = new Set(hidden || []);
  return windows.filter((w) => !names.has((w.processName || '').toLowerCase()));
}
