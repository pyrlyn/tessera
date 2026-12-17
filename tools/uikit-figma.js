#!/usr/bin/env node
// Turns the UI-kit export into Figma plugin scripts (each under 50 000 characters), run in order with
// Figma's plugin API (for example through the Figma MCP `use_figma` tool):
//
//   examples/uikit/.../uikit.kexe --kit-export=KIT_DIR
//   node tools/uikit-figma.js KIT_DIR OUT_DIR      # writes OUT_DIR/00-setup.js, 01-….js, …, NN-light.js
//
// The output follows the structure of the Pyrlyn TUI Kit in Figma. 00-setup.js creates (or clears) the
// "TUI UIkit" page and the variables: "TUI · Color" (terminal fg/bg and the 16 ANSI colors, Dark and Light
// modes), "TUI · Themes" (the ui/ roles, aliases of those colors that match the Theme fields) and
// "TUI · Grid" (cell and type metrics); then the header and the color foundations. Like the kit, the page is
// split into Figma sections stacked top to bottom: Foundations, Atoms, Molecules, Organisms and Examples.
// Every following script adds one component set per component to the section of its level (from the
// export), its variants laid out as a grid (columns = the State property, rows = the other properties).
// Every cell color is bound to a variable, so switching the mode re-themes everything. The last two scripts
// add the interaction-state guide (Foundations) and a Light-mode preview (Examples).
const fs = require('fs');
const path = require('path');

const [kitDir, outDir] = process.argv.slice(2);
if (!kitDir || !outDir) {
  console.error('usage: node tools/uikit-figma.js KIT_DIR OUT_DIR');
  process.exit(2);
}
const LIMIT = 49000;
// Smaller batches keep each script's work (nodes created) well inside the plugin time limit.
const DATA_PER_SCRIPT = 12000;

const index = JSON.parse(fs.readFileSync(path.join(kitDir, 'index.json'), 'utf8'));
const comps = [];
const byName = new Map();
for (const c of index) {
  let g = byName.get(c.component);
  if (!g) {
    if (!c.level) throw new Error(`${c.component} has no level: re-export the kit with the current uikit`);
    g = { level: c.level, category: c.category, component: c.component, usage: c.usage, about: c.about || '', cells: [] };
    byName.set(c.component, g);
    comps.push(g);
  }
  const d = JSON.parse(fs.readFileSync(path.join(kitDir, c.file), 'utf8'));
  // Only the styled runs are needed; drop default-styled runs to keep the payload small.
  const runs = d.runs.filter(r => r[3] !== -1 || r[4] !== -1 || r[5] !== 0);
  g.cells.push({ v: c.variant, c: c.cols, r: c.rows, l: d.lines, s: runs });
}

const ANSI = ['black', 'red', 'green', 'yellow', 'blue', 'magenta', 'cyan', 'white',
  'bright-black', 'bright-red', 'bright-green', 'bright-yellow', 'bright-blue', 'bright-magenta', 'bright-cyan', 'bright-white'];

// Shared by every script: fonts, variable lookup, page and the cell renderer.
const PRELUDE = String.raw`
const ANSI = ${JSON.stringify(ANSI)};
const CW = 8.4, LH = 18, FS = 14, CP = 10;
const MONO = 'JetBrains Mono';
const hex = h => ({ r: parseInt(h.slice(1, 3), 16) / 255, g: parseInt(h.slice(3, 5), 16) / 255, b: parseInt(h.slice(5, 7), 16) / 255 });
const solid = h => ({ type: 'SOLID', color: hex(h) });
const F = { R: { family: MONO, style: 'Regular' }, B: { family: MONO, style: 'Bold' }, I: { family: MONO, style: 'Italic' }, BI: { family: MONO, style: 'Bold Italic' },
  IR: { family: 'Inter', style: 'Regular' }, IM: { family: 'Inter', style: 'Medium' }, IS: { family: 'Inter', style: 'Semi Bold' }, IB: { family: 'Inter', style: 'Bold' } };
for (const k of Object.keys(F)) { try { await figma.loadFontAsync(F[k]); } catch (e) { F[k] = k === 'I' ? F.R : k === 'BI' ? F.B : k.startsWith('I') ? { family: 'Inter', style: 'Regular' } : F.R; } }
const DOC = { text: '#E6E8EF', muted: '#8A90A2', faint: '#3A4052', chip: '#161922' };
// Names shared with the Pyrlyn TUI Kit.
const PAGE = 'TUI UIkit', PALETTE = 'TUI · Color', THEMES = 'TUI · Themes', GRID = 'TUI · Grid';

async function kitPage() {
  let page = figma.root.children.find(p => p.name === PAGE);
  if (!page) { page = figma.createPage(); page.name = PAGE; }
  await figma.setCurrentPageAsync(page);
  return page;
}
// The kit page's Figma sections, top to bottom; content starts at (SX, STOP) inside each.
const LEVELS = ['Foundations', 'Atoms', 'Molecules', 'Organisms', 'Examples'];
const SECTION_W = 3624, SX = 80, STOP = 96, SGAP = 240;
function kitSection(page, name) {
  let s = page.children.find(n => n.type === 'SECTION' && n.name === name);
  if (!s) { s = figma.createSection(); s.name = name; s.fills = []; page.appendChild(s); s.resizeWithoutConstraints(SECTION_W, 400); }
  return s;
}
// Where the next block goes in a section: below its content. The last category heading tells which
// category the section ends with.
function sectionEnd(s) {
  const y = s.children.reduce((m, n) => Math.max(m, n.y + n.height), 0);
  const cats = s.children.filter(n => n.name.startsWith('Category / ')).sort((a, b) => a.y - b.y);
  return { y: y > 0 ? y + 96 : STOP, cat: cats.length ? cats[cats.length - 1].name.slice(11) : '' };
}
// Grows each section to its content and stacks the sections in LEVELS order.
function layoutSections(page) {
  let y = 0;
  for (const name of LEVELS) {
    const s = page.children.find(n => n.type === 'SECTION' && n.name === name); if (!s) continue;
    const bottom = s.children.reduce((m, n) => Math.max(m, n.y + n.height), 0);
    s.resizeWithoutConstraints(SECTION_W, Math.max(400, bottom + SX));
    s.x = 0; s.y = y; y += s.height + SGAP;
  }
  return y;
}
async function kitVars() {
  const col = (await figma.variables.getLocalVariableCollectionsAsync()).find(c => c.name === PALETTE);
  const m = {};
  for (const v of await figma.variables.getLocalVariablesAsync('COLOR')) if (v.variableCollectionId === col.id) m[v.name] = v;
  return { col, m };
}
function docText(s, font, size, color, w) {
  const t = figma.createText(); t.fontName = font; t.fontSize = size; t.characters = s; t.fills = [solid(color)];
  if (w) { t.textAutoResize = 'HEIGHT'; t.resize(w, t.height); }
  return t;
}
// Paint for a snapshot color: -1 default, 0..15 ANSI index, '#rrggbb' literal. Bound to variables.
function makePainter(V) {
  const cache = new Map();
  return (c, fgSide) => {
    const key = c === -1 || c == null ? (fgSide ? 'terminal/fg' : 'terminal/bg') : typeof c === 'number' ? 'ansi/' + ANSI[c] : c;
    if (cache.has(key)) return cache.get(key);
    let p;
    if (key.startsWith('#')) p = solid(key);
    else p = figma.variables.setBoundVariableForPaint({ type: 'SOLID', color: { r: 0, g: 0, b: 0 } }, 'color', V.m[key]);
    cache.set(key, p);
    return p;
  };
}
const wideCp = cp => cp >= 0x1F300 || (cp >= 0x1100 && cp <= 0x115F) || (cp >= 0x2E80 && cp <= 0xA4CF) || (cp >= 0xAC00 && cp <= 0xD7A3) || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0xFF00 && cp <= 0xFF60);
// Draws one exported cell (lines + styled runs) into node at (ox, oy).
function drawCells(node, cell, paint, ox, oy) {
  const byRow = new Map();
  for (const r of cell.s) { if (!byRow.has(r[0])) byRow.set(r[0], []); byRow.get(r[0]).push(r); }
  const key = (c, fgSide) => c === -1 || c == null ? (fgSide ? 'F' : 'B') : String(c);
  for (let y = 0; y < cell.r; y++) {
    const cells = [];
    for (const ch of cell.l[y] || '') { cells.push({ ch, fg: -1, bg: -1, fl: 0 }); if (wideCp(ch.codePointAt(0))) cells.push(null); }
    for (const [, x, len, fg, bg, fl] of byRow.get(y) || []) for (let i = x; i < x + len && i < cells.length; i++) if (cells[i]) Object.assign(cells[i], { fg, bg, fl });
    const bgOf = c => (c.fl & 16) ? [c.fg, true] : (c.bg === -1 ? null : [c.bg, false]);
    let x = 0;
    while (x < cells.length) {
      const c = cells[x]; const b = c && bgOf(c);
      if (!b) { x++; continue; }
      let e = x + 1;
      while (e < cells.length && (!cells[e] || ((bb => bb && key(bb[0], bb[1]) === key(b[0], b[1]))(bgOf(cells[e]))))) e++;
      const r = figma.createRectangle(); r.name = 'bg'; r.resize((e - x) * CW, LH); r.x = ox + x * CW; r.y = oy + y * LH;
      r.fills = [paint(b[0], b[1])]; node.appendChild(r);
      x = e;
    }
    x = 0;
    while (x < cells.length) {
      const c = cells[x];
      if (!c || c.ch === ' ') { x++; continue; }
      const ascii = c.ch.codePointAt(0) < 128;
      let e = x, s = '';
      while (e < cells.length) {
        const d = cells[e];
        if (!d) { e++; continue; }
        if (d.fg !== c.fg || d.bg !== c.bg || d.fl !== c.fl) break;
        if (d.ch !== ' ' && (d.ch.codePointAt(0) < 128) !== ascii) break;
        s += d.ch; e++;
      }
      const text = s.replace(/\s+$/, '');
      if (text) {
        const fl = c.fl, t = figma.createText();
        t.fontName = (fl & 1) && (fl & 4) ? F.BI : (fl & 1) ? F.B : (fl & 4) ? F.I : F.R;
        t.fontSize = FS; t.lineHeight = { unit: 'PIXELS', value: LH }; t.letterSpacing = { unit: 'PIXELS', value: 0 };
        t.characters = text;
        t.fills = [(fl & 16) ? paint(c.bg, false) : paint(c.fg, true)];
        if (fl & 2) t.opacity = 0.6;
        if (fl & 8) t.textDecoration = 'UNDERLINE'; else if (fl & 32) t.textDecoration = 'STRIKETHROUGH';
        t.x = ox + x * CW; t.y = oy + y * LH; node.appendChild(t);
      }
      x = e;
    }
  }
}
`;

const SETUP = String.raw`
const page = await kitPage();
for (const n of [...page.children]) n.remove();
page.backgrounds = [solid('#0B0C11')];

// Color variables: terminal fg/bg and the 16 ANSI colors in a Dark and a Light mode (TUI · Color), the ui/
// roles as aliases of them (TUI · Themes), and the grid metrics (TUI · Grid).
for (const c of await figma.variables.getLocalVariableCollectionsAsync()) if ([PALETTE, THEMES, GRID].includes(c.name)) c.remove();
const col = figma.variables.createVariableCollection(PALETTE);
const dark = col.modes[0].modeId; col.renameMode(dark, 'Dark');
// Plans without multiple modes keep only Dark.
let light = null;
try { light = col.addMode('Light'); } catch (e) {}
const made = {};
const mk = (name, d, l, desc) => {
  const v = figma.variables.createVariable(name, col, 'COLOR');
  v.setValueForMode(dark, hex(d)); if (light) v.setValueForMode(light, hex(l));
  if (desc) v.description = desc;
  made[name] = v; return v;
};
mk('terminal/fg', PAL.dark.fg, PAL.light.fg, 'Default foreground (SGR 39)');
mk('terminal/bg', PAL.dark.bg, PAL.light.bg, 'Default background (SGR 49)');
ANSI.forEach((n, i) => mk('ansi/' + n, PAL.dark.ansi[i], PAL.light.ansi[i], 'ANSI color ' + i));
const themes = figma.variables.createVariableCollection(THEMES);
const system = themes.modes[0].modeId; themes.renameMode(system, 'system (ANSI-16)');
for (const [name, target, desc] of ROLES) {
  const v = figma.variables.createVariable(name, themes, 'COLOR');
  v.setValueForMode(system, figma.variables.createVariableAlias(made[target])); v.description = desc;
}
const grid = figma.variables.createVariableCollection(GRID);
const gridMode = grid.modes[0].modeId; grid.renameMode(gridMode, 'Value');
for (const [name, value, desc] of GRID_VARS) {
  const v = figma.variables.createVariable(name, grid, 'FLOAT');
  v.setValueForMode(gridMode, value); v.description = desc;
}

// Header.
const found = kitSection(page, 'Foundations');
const header = figma.createFrame(); header.name = 'Header'; header.fills = []; found.appendChild(header); header.x = SX; header.y = STOP;
const h1 = docText('Pyrlyn TUI Kit', F.IB, 56, DOC.text); header.appendChild(h1);
const sub = docText(SUBTITLE, F.IR, 18, DOC.muted, 1100); sub.y = 80; header.appendChild(sub);
const meta = docText(META, F.IR, 14, DOC.muted, 1100); meta.y = sub.y + sub.height + 16; header.appendChild(meta);
header.resize(1200, meta.y + meta.height);

// Foundations: the palette in both modes.
let y = header.y + header.height + 96;
const ft = docText('Foundations', F.IB, 40, DOC.text); found.appendChild(ft); ft.x = SX; ft.y = y; y += 72;
const pal = figma.createFrame(); pal.name = 'Color / Terminal palette'; pal.fills = []; found.appendChild(pal); pal.x = SX; pal.y = y;
const pt = docText('Colors', F.IS, 24, DOC.text); pal.appendChild(pt);
const pd = docText('Use ' + PALETTE + ' for the base terminal palette; switch its mode to preview a light terminal. ' + THEMES + ' maps the shared ui/ roles to ANSI colors. Widgets only use the terminal\'s own palette (and reverse video), so a Tessera app follows the user\'s terminal theme.', F.IR, 14, DOC.muted, 1000);
pd.y = 40; pal.appendChild(pd);
const names = ['terminal/fg', 'terminal/bg', ...ANSI.map(n => 'ansi/' + n)];
const SW = 150, SH = 64;
let py = pd.y + pd.height + 24;
[[dark, 'Dark'], [light, 'Light']].filter(m => m[0]).forEach(([mode, label], mi) => {
  const row = figma.createFrame(); row.name = label; row.fills = []; row.x = 0; row.y = py; pal.appendChild(row);
  row.setExplicitVariableModeForCollection(col, mode);
  const lt = docText(label, F.IM, 14, DOC.muted); row.appendChild(lt);
  names.forEach((n, i) => {
    const cx = (i % 9) * (SW + 12), cy = 28 + Math.floor(i / 9) * (SH + 44);
    const r = figma.createRectangle(); r.name = n; r.resize(SW, SH); r.x = cx; r.y = cy; r.cornerRadius = 8;
    r.fills = [figma.variables.setBoundVariableForPaint({ type: 'SOLID', color: { r: 0, g: 0, b: 0 } }, 'color', made[n])];
    r.strokes = [solid('#262B3A')]; r.strokeWeight = 1; row.appendChild(r);
    const v = mi === 0 ? (n === 'terminal/fg' ? PAL.dark.fg : n === 'terminal/bg' ? PAL.dark.bg : PAL.dark.ansi[ANSI.indexOf(n.slice(5))])
                       : (n === 'terminal/fg' ? PAL.light.fg : n === 'terminal/bg' ? PAL.light.bg : PAL.light.ansi[ANSI.indexOf(n.slice(5))]);
    const t = docText(n.replace('ansi/', '') + '\n' + v.toUpperCase(), F.IR, 12, DOC.muted); t.x = cx; t.y = cy + SH + 6; row.appendChild(t);
  });
  row.resize(9 * (SW + 12), 28 + 2 * (SH + 44));
  py += row.height + 24;
});
const sem = docText('Semantic aliases: ' + SEMANTIC.map(s => s[0] + ' → ' + s[1].replace('ansi/', '')).join(' · '), F.IR, 13, DOC.muted, 1400);
sem.y = py; pal.appendChild(sem);
const ty = docText('Type: ' + MONO + ' 14 / 18 — one cell is 8.4 × 18 px. Bold, dim (60 % opacity), italic, underline, strikethrough and reverse video come from the terminal\'s SGR attributes.', F.IR, 13, DOC.muted, 1400);
ty.y = sem.y + sem.height + 8; pal.appendChild(ty);
pal.resize(9 * (SW + 12), ty.y + ty.height);
return { page: page.id, variables: Object.keys(made).length + ROLES.length + GRID_VARS.length, modes: col.modes.map(m => m.name), end: layoutSections(page) };
`;

const SECTIONS = String.raw`
const page = await kitPage();
const V = await kitVars();
const paint = makePainter(V);
const out = [];
for (const comp of DATA) {
  // A re-run replaces the component wherever it was, then appends it to the section of its level.
  for (const parent of [page, ...page.children.filter(n => n.type === 'SECTION')]) {
    for (const n of parent.children.filter(n => n.name === 'Section / ' + comp.component)) n.remove();
  }
  const level = kitSection(page, comp.level);
  let { y, cat } = sectionEnd(level);
  if (comp.category !== cat) {
    const ct = docText(comp.category, F.IB, 40, DOC.text); ct.name = 'Category / ' + comp.category; level.appendChild(ct); ct.x = SX; ct.y = y;
    const line = figma.createRectangle(); line.name = 'rule'; line.resize(1400, 1); level.appendChild(line); line.x = SX; line.y = y + 64; line.fills = [solid(DOC.faint)];
    y += 112;
  }
  const sec = figma.createFrame(); sec.name = 'Section / ' + comp.component; sec.fills = []; sec.clipsContent = false; level.appendChild(sec); sec.x = SX; sec.y = y;
  const title = docText(comp.component, F.IS, 24, DOC.text); sec.appendChild(title);
  let top = 40;
  if (comp.about) { const ab = docText(comp.about, F.IR, 14, DOC.muted, 900); ab.y = top; sec.appendChild(ab); top += ab.height + 12; }
  const chip = figma.createFrame(); chip.name = 'Usage'; chip.layoutMode = 'HORIZONTAL'; chip.primaryAxisSizingMode = 'AUTO'; chip.counterAxisSizingMode = 'AUTO';
  chip.paddingLeft = chip.paddingRight = 10; chip.paddingTop = chip.paddingBottom = 6; chip.cornerRadius = 6; chip.fills = [solid(DOC.chip)];
  const code = docText(comp.usage, F.R, 13, '#C4B9FF'); chip.appendChild(code); chip.y = top; sec.appendChild(chip);
  top += 44;

  // Grid axes: columns are the State values (or the last property), rows the remaining properties.
  const props = comp.cells.map(c => Object.fromEntries(c.v.split(', ').map(kv => kv.split('='))));
  const names = Object.keys(props[0]);
  const colProp = names.includes('State') ? 'State' : names[names.length - 1];
  const rowProps = names.filter(n => n !== colProp);
  const colVals = [...new Set(props.map(p => p[colProp]))];
  const rowKeys = [...new Set(props.map(p => rowProps.map(n => p[n]).join(' · ')))];

  const comps = comp.cells.map((cell, i) => {
    const node = figma.createComponent(); node.name = cell.v;
    node.resize(Math.round(cell.c * CW + CP * 2), cell.r * LH + CP * 2);
    node.fills = [paint(-1, false)]; node.cornerRadius = 6; node.clipsContent = true;
    drawCells(node, cell, paint, CP, CP);
    node.description = comp.usage;
    return node;
  });
  const colW = colVals.map(v => Math.max(...comps.filter((_, i) => props[i][colProp] === v).map(n => n.width)));
  const rowH = rowKeys.map(k => Math.max(...comps.filter((_, i) => rowProps.map(n => props[i][n]).join(' · ') === k).map(n => n.height)));
  const GX = 24, GY = 20, PAD = 24;
  const colX = colW.map((_, i) => PAD + colW.slice(0, i).reduce((a, b) => a + b + GX, 0));
  const rowY = rowH.map((_, i) => PAD + rowH.slice(0, i).reduce((a, b) => a + b + GY, 0));

  const set = figma.combineAsVariants(comps, sec);
  set.name = comp.component;
  set.description = (comp.about ? comp.about + '\n\n' : '') + comp.usage;
  comps.forEach((n, i) => {
    n.x = colX[colVals.indexOf(props[i][colProp])];
    n.y = rowY[rowKeys.indexOf(rowProps.map(k => props[i][k]).join(' · '))];
  });
  set.resizeWithoutConstraints(colX[colX.length - 1] + colW[colW.length - 1] + PAD, rowY[rowY.length - 1] + rowH[rowH.length - 1] + PAD);
  set.fills = [solid('#11131A')]; set.cornerRadius = 12;
  set.strokes = [solid('#7B61FF')]; set.dashPattern = [6, 4]; set.strokeWeight = 1;

  // Row labels on the left, column labels on top.
  const rowLabels = rowProps.length ? rowKeys.map(k => docText(k, F.IM, 13, DOC.muted)) : [];
  const labelW = rowLabels.length ? Math.max(...rowLabels.map(t => t.width)) + 24 : 0;
  set.x = labelW; set.y = top + 24;
  rowLabels.forEach((t, i) => { sec.appendChild(t); t.x = 0; t.y = set.y + rowY[i] + CP + (LH - t.height) / 2; });
  colVals.forEach((v, i) => { const t = docText(v, F.IM, 13, DOC.muted); sec.appendChild(t); t.x = set.x + colX[i]; t.y = top; });
  sec.resize(Math.max(set.x + set.width, title.width, chip.width), set.y + set.height);
  out.push({ level: comp.level, component: comp.component, set: set.id, variants: comps.length });
}
return { end: layoutSections(page), sections: out };
`;

// The interaction-state guide of the kit: how focus, disabled, selected and error look, and the borders.
const STATES = String.raw`
const page = await kitPage();
const found = kitSection(page, 'Foundations');
for (const n of found.children.filter(n => n.name === 'Foundations / State guide')) n.remove();
const sec = figma.createFrame(); sec.name = 'Foundations / State guide'; sec.cornerRadius = 16;
sec.fills = [solid('#11131A')]; found.appendChild(sec); sec.x = SX; sec.y = sectionEnd(found).y;
const title = docText('Interaction states', F.IS, 24, DOC.text); title.x = 40; title.y = 36; sec.appendChild(title);
const sets = page.findAll(n => n.type === 'COMPONENT_SET');
let placed = 0, bottom = 190;
STATE_GUIDE.forEach(([name, about, setName, variant], i) => {
  const x = 40 + i * 366;
  const h = docText(name, F.IS, 18, DOC.text); h.x = x; h.y = 111; sec.appendChild(h);
  const d = docText(about, F.IR, 14, DOC.muted); d.x = x; d.y = 144; sec.appendChild(d);
  const set = sets.find(s => s.name === setName); if (!set) return;
  const c = set.children.find(n => n.name === variant); if (!c) return;
  const inst = c.createInstance(); inst.x = x; inst.y = 190; sec.appendChild(inst);
  bottom = Math.max(bottom, inst.y + inst.height); placed++;
});
const bh = docText('Borders', F.IS, 18, DOC.text); bh.x = 40; bh.y = bottom + 43; sec.appendChild(bh);
const bl = docText(BORDERS, F.R, 20, DOC.text); bl.x = 40; bl.y = bh.y + 48; sec.appendChild(bl);
sec.resize(1560, bl.y + bl.height + 64);
layoutSections(page);
return { placed, id: sec.id };
`;

// Last script: a few components placed in the Light mode, to show the re-theming.
const LIGHT = String.raw`
const page = await kitPage();
const V = await kitVars();
const lightMode = V.col.modes.find(m => m.name === 'Light');
if (!lightMode) return { skipped: 'no Light mode (the plan allows one mode per collection)' };
const light = lightMode.modeId;
const examples = kitSection(page, 'Examples');
for (const n of examples.children.filter(n => n.name === 'Theme / Light preview')) n.remove();
const sec = figma.createFrame(); sec.name = 'Theme / Light preview'; sec.cornerRadius = 16; examples.appendChild(sec); sec.x = SX; sec.y = sectionEnd(examples).y;
sec.fills = [figma.variables.setBoundVariableForPaint({ type: 'SOLID', color: { r: 1, g: 1, b: 1 } }, 'color', V.m['terminal/bg'])];
sec.setExplicitVariableModeForCollection(V.col, light);
const title = docText('Light terminal preview', F.IS, 24, '#1E2230'); title.x = 32; title.y = 28; sec.appendChild(title);
const note = docText('The same components with the "' + PALETTE + '" collection set to Light.', F.IR, 14, '#565D70', 900); note.x = 32; note.y = 64; sec.appendChild(note);
const sets = page.findAll(n => n.type === 'COMPONENT_SET');
let x = 32, rowY = 112, rowH = 0, placed = 0;
for (const [setName, variant] of PICKS) {
  const set = sets.find(s => s.name === setName); if (!set) continue;
  const c = set.children.find(n => n.name === variant) || set.defaultVariant;
  const inst = c.createInstance();
  if (x + inst.width > 1400) { x = 32; rowY += rowH + 24; rowH = 0; }
  inst.x = x; inst.y = rowY; sec.appendChild(inst);
  x += inst.width + 24; rowH = Math.max(rowH, inst.height); placed++;
}
sec.resize(1464, rowY + rowH + 32);
layoutSections(page);
return { placed, id: sec.id };
`;

const PAL = {
  dark: { fg: '#C5CAD8', bg: '#0D0F15', ansi: ['#1E2230', '#F87171', '#4ADE9A', '#F6C35B', '#6F9CF9', '#9B8CFF', '#67D3F5', '#9AA1B5', '#565D70', '#FCA5A5', '#86EFBF', '#FCD98B', '#A3BFFF', '#C4B9FF', '#A5E6FA', '#EDEFF5'] },
  light: { fg: '#262A36', bg: '#FBFBFD', ansi: ['#1E2230', '#D33A3A', '#1A8F5A', '#A86A12', '#2F6FE0', '#6E4FD8', '#0F7F9A', '#D5D9E2', '#7A8094', '#E05252', '#25A86B', '#C27F1A', '#4C86EB', '#8468E6', '#1B95B3', '#EEF0F5'] },
};
// The short alias list printed under the palette.
const SEMANTIC = [
  ['accent', 'ansi/magenta', 'Focus, selection and primary actions'],
  ['muted', 'ansi/bright-black', 'Secondary text, borders, placeholders'],
  ['info', 'ansi/cyan', 'Informational intent'],
  ['success', 'ansi/green', 'Success intent'],
  ['warning', 'ansi/yellow', 'Warning intent'],
  ['danger', 'ansi/red', 'Danger intent and validation errors'],
  ['on-accent', 'ansi/black', 'Text on accent fills'],
];
// The ui/ roles of TUI · Themes and the Theme fields they stand for.
const ROLES = [
  ['ui/surface', 'terminal/bg', 'Terminal background behind every widget'],
  ['ui/foreground', 'terminal/fg', 'Theme.text: normal text'],
  ['ui/accent', 'ansi/magenta', 'Theme.accent: links, the active tab, primary actions'],
  ['ui/focus', 'ansi/magenta', 'Theme.accentStrong and Theme.borderFocused: the focused control'],
  ['ui/selected', 'ansi/magenta', 'Theme.selection and Theme.selectionInactive: the cursor row'],
  ['ui/disabled', 'ansi/bright-black', 'Theme.disabled: labels, frames and fills of disabled controls'],
  ['ui/border', 'ansi/bright-black', 'Theme.border: box and field borders'],
  ['ui/info', 'ansi/cyan', 'Theme.info: Intent.Info'],
  ['ui/success', 'ansi/green', 'Theme.success: Intent.Success'],
  ['ui/warning', 'ansi/yellow', 'Theme.warning: Intent.Warning'],
  ['ui/error', 'ansi/red', 'Theme.danger: Intent.Danger and validation errors'],
  ['ui/on-accent', 'ansi/black', 'Theme.onAccent: text on accent and intent fills'],
];
const GRID_VARS = [
  ['cell/width', 8.4, 'Width of one terminal cell in px'],
  ['cell/height', 18, 'Height of one terminal cell (line height) in px'],
  ['type/size', 14, 'JetBrains Mono font size in px'],
  ['type/dim-opacity', 0.6, 'Opacity that renders the SGR dim attribute'],
  ['columns/compact', 60, 'A narrow terminal'],
  ['columns/standard', 80, 'The classic terminal width'],
  ['columns/wide', 140, 'A wide terminal'],
];
const STATE_GUIDE = [
  ['Focus', 'Edge marks and accent', 'Button', 'Style=Filled, State=Focused'],
  ['Disabled', 'Muted label or fill', 'Button', 'Style=Filled, State=Disabled'],
  ['Selected', 'Row marker and accent', 'List', 'State=Default'],
  ['Error', 'Border and message', 'Text field', 'Style=Boxed, State=Error'],
];
const BORDERS = '╭─╮  Rounded      ┌─┐  Single      ╔═╗  Double      ┏━┓  Heavy      +-+  ASCII';
const SUBTITLE = 'Terminal components for Pyrlyn applications: every control of the Tessera Kotlin/Native library in each of its states, rendered by the library itself (uikit --kit-export) and drawn cell by cell on the terminal grid.';
const META = 'JetBrains Mono 14/18    ·    8.4 × 18 px per cell    ·    Unicode / ASCII    ·    Dark / Light';
const PICKS = [
  ['Button', 'Style=Filled, State=Default'], ['Button', 'Style=Outlined, State=Focused'], ['Button', 'Style=Boxed, State=Default'],
  ['Checkbox', 'Checked=On, State=Focused'], ['Switch', 'On=On, State=Default'], ['Radio group', 'Layout=Horizontal, State=Focused'],
  ['Text field', 'Style=Boxed, State=Focused'], ['Text field', 'Style=Boxed, State=Error'], ['Select', 'Style=Boxed, State=Open'],
  ['Autocomplete', 'Style=Boxed, State=Open'], ['Segmented', 'State=Focused'], ['Date picker', 'State=Focused'],
  ['Table', 'State=Focused'], ['Tabs', 'State=Focused'], ['Progress bar', 'Style=Smooth, Tone=Accent'],
  ['Badge', 'Style=Filled, Tone=Success'], ['Toast', 'Tone=Success'], ['Dialog', 'Type=Confirm'],
];

for (const [name, variant] of PICKS) {
  if (!index.some(c => c.component === name && c.variant === variant)) throw new Error(`light preview pick not in the kit: ${name} / ${variant}`);
}
for (const [, , name, variant] of STATE_GUIDE) {
  if (!index.some(c => c.component === name && c.variant === variant)) throw new Error(`state guide pick not in the kit: ${name} / ${variant}`);
}

fs.mkdirSync(outDir, { recursive: true });
for (const f of fs.readdirSync(outDir)) if (/^\d\d-.*\.js$/.test(f)) fs.unlinkSync(path.join(outDir, f));
const consts = `const PAL = ${JSON.stringify(PAL)};\nconst SEMANTIC = ${JSON.stringify(SEMANTIC)};\nconst ROLES = ${JSON.stringify(ROLES)};\nconst GRID_VARS = ${JSON.stringify(GRID_VARS)};\nconst SUBTITLE = ${JSON.stringify(SUBTITLE)};\nconst META = ${JSON.stringify(META)};\n`;
const files = [];
const write = (name, code) => {
  if (code.length > LIMIT) throw new Error(`${name} is ${code.length} characters`);
  fs.writeFileSync(path.join(outDir, name), code);
  files.push([name, code.length]);
};
write('00-setup.js', consts + PRELUDE + SETUP);

// Pack whole components into scripts under the size limit.
let batch = [];
let n = 1;
const flush = () => {
  if (!batch.length) return;
  write(`${String(n).padStart(2, '0')}-${batch[0].component.toLowerCase().replace(/[^a-z0-9]+/g, '-')}.js`, `const DATA = ${JSON.stringify(batch)};\n` + PRELUDE + SECTIONS);
  n++;
  batch = [];
};
const base = PRELUDE.length + SECTIONS.length + 40;
for (const c of comps) {
  const size = JSON.stringify(c).length;
  if (base + size > LIMIT) {
    // A component too large for one script: split its cells, the later parts append to the same set name.
    throw new Error(`component ${c.component} alone is ${size} characters; reduce its states`);
  }
  if (batch.length && (base + JSON.stringify(batch).length + size + 1 > LIMIT || JSON.stringify(batch).length + size > DATA_PER_SCRIPT)) flush();
  batch.push(c);
}
flush();
write(`${String(n).padStart(2, '0')}-states.js`, `const STATE_GUIDE = ${JSON.stringify(STATE_GUIDE)};\nconst BORDERS = ${JSON.stringify(BORDERS)};\n` + PRELUDE + STATES);
n++;
write(`${String(n).padStart(2, '0')}-light.js`, `const PICKS = ${JSON.stringify(PICKS)};\n` + PRELUDE + LIGHT);
for (const [f, len] of files) console.log(f, len);
