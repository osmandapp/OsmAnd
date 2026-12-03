// TopoPrint as a web extension: every map operation goes through the osmand.* API.
// OsmAnd knows nothing about paper, UTM or scale bars - this file does all of it.
const $ = (id) => document.getElementById(id);
const PAPER = { A5: [148, 210], A4: [210, 297], A3: [297, 420] };
const MARGIN = { top: 20, bottom: 30, left: 12, right: 12 };
const MAX_TILE = 2048;

let map = null;      // last osmand.getMap() state
let frame = null;    // current sheet geometry
let sheet = null;    // last composed sheet {svg, name}
let locked = false;  // frame stops following the map while a sheet is shown

function settings() {
  return {
    paper: $('paper').value, orient: $('orient').value, scale: +$('scale').value,
    dpi: +$('dpi').value, title: $('title').value.trim()
  };
}

async function restoreSettings() {
  try {
    const s = JSON.parse(await osmand.storage.get('settings') || '{}');
    for (const k of ['paper', 'orient', 'scale', 'dpi', 'title']) if (s[k] != null) $(k).value = s[k];
  } catch (e) { console.warn(e); }
}

// ---- geometry ----
function computeFrame(center, s) {
  let [w, h] = PAPER[s.paper];
  if (s.orient === 'l') [w, h] = [h, w];
  const mapRect = { x: MARGIN.left, y: MARGIN.top, w: w - MARGIN.left - MARGIN.right, h: h - MARGIN.top - MARGIN.bottom };
  const cos = Math.cos(center.lat * Math.PI / 180);
  const groundW = mapRect.w / 1000 * s.scale, groundH = mapRect.h / 1000 * s.scale;
  const c = UTM.merc(center.lat, center.lon);
  const W = groundW / cos, H = groundH / cos; // Web Mercator metres: scale is true at the centre latitude
  const m = { x0: c.x - W / 2, x1: c.x + W / 2, y0: c.y - H / 2, y1: c.y + H / 2 };
  const nw = UTM.unmerc(m.x0, m.y1), se = UTM.unmerc(m.x1, m.y0);
  const px = { w: Math.round(mapRect.w / 25.4 * s.dpi), h: Math.round(mapRect.h / 25.4 * s.dpi) };
  const zone = UTM.zoneOf(center.lat, center.lon);
  return { s, paper: { w, h }, mapRect, m, W, H, groundW, groundH, center, px, zone,
    bbox: { north: nw.lat, west: nw.lon, south: se.lat, east: se.lon } };
}

function toPaper(f, lat, lon) {
  const p = UTM.merc(lat, lon);
  return [f.mapRect.x + (p.x - f.m.x0) / f.W * f.mapRect.w, f.mapRect.y + (f.m.y1 - p.y) / f.H * f.mapRect.h];
}

// ---- live frame on the map ----
async function showFrame() {
  if (!map || locked) return;
  frame = computeFrame(map.visibleCenter, settings());
  const b = frame.bbox;
  await osmand.setOverlay({ shapes: [{
    type: 'polygon', stroke: '#d32f2f', fill: '#18d32f2f', width: 2.5,
    points: [[b.north, b.west], [b.north, b.east], [b.south, b.east], [b.south, b.west]]
  }] });
  const km = (v) => (v / 1000).toFixed(v < 10000 ? 1 : 0);
  $('info').textContent = `Map ${frame.mapRect.w}×${frame.mapRect.h} mm · ground ${km(frame.groundW)}×${km(frame.groundH)} km · `
    + `UTM ${frame.zone}${UTM.band(frame.center.lat)} · ${frame.px.w}×${frame.px.h} px`;
}

async function fitFrame() {
  if (!frame) return;
  const vis = map.visibleHeight, mpp = map.metersPerPixel;
  const need = Math.max(frame.groundW / (0.8 * map.width), frame.groundH / (0.8 * vis));
  const zoom = Math.floor(map.zoom + Math.log2(mpp / need));
  const c = frame.center;
  await osmand.setMap({ zoom });
  const m2 = await osmand.getMap();
  // keep the frame centre in the middle of the visible part of the map (above the panel)
  const mercPerPx = m2.metersPerPixel / Math.cos(c.lat * Math.PI / 180);
  const p = UTM.merc(c.lat, c.lon);
  const ll = UTM.unmerc(p.x, p.y - (m2.height / 2 - m2.visibleHeight / 2) * mercPerPx);
  await osmand.setMap({ lat: ll.lat, lon: ll.lon });
}

// ---- rendering ----
async function renderTiles(f, density, progress) {
  const nx = Math.ceil(f.px.w / MAX_TILE), ny = Math.ceil(f.px.h / MAX_TILE);
  const tiles = [];
  for (let j = 0; j < ny; j++) {
    for (let i = 0; i < nx; i++) {
      const pxL = Math.round(f.px.w * i / nx), pxR = Math.round(f.px.w * (i + 1) / nx);
      const pxT = Math.round(f.px.h * j / ny), pxB = Math.round(f.px.h * (j + 1) / ny);
      const west = UTM.unmerc(f.m.x0 + f.W * pxL / f.px.w, 0).lon, east = UTM.unmerc(f.m.x0 + f.W * pxR / f.px.w, 0).lon;
      const north = UTM.unmerc(0, f.m.y1 - f.H * pxT / f.px.h).lat, south = UTM.unmerc(0, f.m.y1 - f.H * pxB / f.px.h).lat;
      progress(`Rendering ${tiles.length + 1}/${nx * ny}…`);
      const r = await osmand.renderMap({ north, south, west, east, width: pxR - pxL, height: pxB - pxT, density });
      tiles.push({ r, x: f.mapRect.x + f.mapRect.w * pxL / f.px.w, y: f.mapRect.y + f.mapRect.h * pxT / f.px.h,
        w: f.mapRect.w * (pxR - pxL) / f.px.w, h: f.mapRect.h * (pxB - pxT) / f.px.h });
    }
  }
  return tiles;
}

// ---- sheet composition (SVG in millimetres) ----
const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const n1 = (v) => v.toFixed(2);

function gridStep(scale) {
  const table = { 10000: 500, 25000: 1000, 50000: 1000, 100000: 2000 };
  if (table[scale]) return table[scale];
  return [100, 200, 500, 1000, 2000, 5000, 10000].find((st) => st * 1000 / scale >= 18) || 10000;
}

function crossing(poly, axis, value) {
  for (let i = 1; i < poly.length; i++) {
    const a = poly[i - 1], b = poly[i];
    if ((a[axis] - value) * (b[axis] - value) <= 0 && a[axis] !== b[axis]) {
      const t = (value - a[axis]) / (b[axis] - a[axis]);
      return [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t];
    }
  }
  return null;
}

function kmLabel(v, step) {
  const km = v / 1000, hi = Math.floor(km / 100), lo = km - hi * 100;
  const loTxt = step < 1000 ? lo.toFixed(1).padStart(4, '0') : String(Math.round(lo)).padStart(2, '0');
  return `<tspan font-size="1.7">${hi}</tspan>${loTxt}`;
}

function utmGrid(f) {
  const { mapRect: r, zone } = f, south = f.center.lat < 0, step = gridStep(f.s.scale);
  const b = f.bbox, pts = [];
  for (let k = 0; k <= 10; k++) {
    const t = k / 10;
    pts.push([b.north, b.west + (b.east - b.west) * t], [b.south, b.west + (b.east - b.west) * t],
      [b.south + (b.north - b.south) * t, b.west], [b.south + (b.north - b.south) * t, b.east]);
  }
  const u = pts.map(([la, lo]) => UTM.forward(la, lo, zone));
  const eMin = Math.min(...u.map((p) => p.E)), eMax = Math.max(...u.map((p) => p.E));
  const nMin = Math.min(...u.map((p) => p.N)), nMax = Math.max(...u.map((p) => p.N));
  let lines = '', labels = '';
  const poly = (fn) => {
    const out = [];
    for (let k = 0; k <= 24; k++) { const ll = fn(k / 24); out.push(toPaper(f, ll.lat, ll.lon)); }
    return out;
  };
  for (let e = Math.ceil(eMin / step) * step; e <= eMax; e += step) {
    const p = poly((t) => UTM.inverse(e, nMin + (nMax - nMin) * t, zone, south));
    lines += `<polyline points="${p.map((q) => q.map(n1).join(',')).join(' ')}"/>`;
    const top = crossing(p, 1, r.y), bot = crossing(p, 1, r.y + r.h);
    if (top && top[0] > r.x + 2 && top[0] < r.x + r.w - 2) labels += `<text x="${n1(top[0])}" y="${n1(r.y - 1.2)}" text-anchor="middle">${kmLabel(e, step)}</text>`;
    if (bot && bot[0] > r.x + 2 && bot[0] < r.x + r.w - 2) labels += `<text x="${n1(bot[0])}" y="${n1(r.y + r.h + 3.2)}" text-anchor="middle">${kmLabel(e, step)}</text>`;
  }
  for (let n = Math.ceil(nMin / step) * step; n <= nMax; n += step) {
    const p = poly((t) => UTM.inverse(eMin + (eMax - eMin) * t, n, zone, south));
    lines += `<polyline points="${p.map((q) => q.map(n1).join(',')).join(' ')}"/>`;
    const left = crossing(p, 0, r.x), right = crossing(p, 0, r.x + r.w);
    if (left && left[1] > r.y + 2 && left[1] < r.y + r.h - 2) labels += `<text x="${n1(r.x - 0.8)}" y="${n1(left[1] + 0.8)}" text-anchor="end">${kmLabel(n, step)}</text>`;
    if (right && right[1] > r.y + 2 && right[1] < r.y + r.h - 2) labels += `<text x="${n1(r.x + r.w + 0.8)}" y="${n1(right[1] + 0.8)}">${kmLabel(n, step)}</text>`;
  }
  return { lines, labels, step };
}

function scaleBar(f, x, y) {
  const mmPerKm = 1e6 / f.s.scale;
  const len = [0.2, 0.5, 1, 2, 5, 10].filter((L) => L * mmPerKm <= 62).pop();
  const seg = 5, segMm = len * mmPerKm / seg;
  let g = '';
  for (let i = 0; i < seg; i++) g += `<rect x="${n1(x + i * segMm)}" y="${y}" width="${n1(segMm)}" height="1.4" fill="${i % 2 ? '#fff' : '#000'}" stroke="#000" stroke-width="0.15"/>`;
  const fmt = (v) => (v < 1 ? `${Math.round(v * 1000)} m` : `${+v.toFixed(2)} km`);
  g += `<text x="${x}" y="${y - 0.8}" text-anchor="middle">0</text>`;
  g += `<text x="${n1(x + len * mmPerKm / 2)}" y="${y - 0.8}" text-anchor="middle">${fmt(len / 2)}</text>`;
  g += `<text x="${n1(x + len * mmPerKm)}" y="${y - 0.8}" text-anchor="middle">${fmt(len)}</text>`;
  g += `<text x="${x}" y="${y + 4.6}" font-size="2.6" font-weight="600">Scale 1:${f.s.scale.toLocaleString('en').replace(/,/g, ' ')}</text>`;
  return g;
}

function declinationDiagram(cx, base, decl, conv) {
  const L = 17;
  const vis = (a, min) => (Math.abs(a) < min ? Math.sign(a || 1) * min : a); // tiny angles drawn wider, not to scale
  const ray = (angle, color, label, head) => {
    const r = angle * Math.PI / 180, x = cx + L * Math.sin(r), y = base - L * Math.cos(r);
    return `<line x1="${cx}" y1="${base}" x2="${n1(x)}" y2="${n1(y)}" stroke="${color}" stroke-width="0.35"/>`
      + (head || '') + `<text x="${n1(x)}" y="${n1(y - 1)}" text-anchor="${angle < -1 ? 'end' : angle > 1 ? 'start' : 'middle'}" fill="${color}" font-size="2.2">${label}</text>`;
  };
  const gn = vis(conv, 8), mn = Math.sign(decl - conv || 1) === Math.sign(gn) ? gn + Math.sign(gn) * 9 : vis(decl, 8);
  const fmt = (a) => `${Math.abs(a).toFixed(1)}° ${a >= 0 ? 'E' : 'W'}`;
  return ray(0, '#000', '★', '') + ray(gn, '#1565c0', 'GN') + ray(mn, '#c62828', 'MN')
    + `<text x="${cx + 8}" y="${base - 6}" font-size="1.9">GN ${fmt(conv)}</text>`
    + `<text x="${cx + 8}" y="${base - 3.4}" font-size="1.9">MN ${fmt(decl)}</text>`
    + `<text x="${cx + 8}" y="${base - 0.8}" font-size="1.9">G–M ${fmt(decl - conv)}</text>`;
}

async function composeSheet(f, tiles) {
  const { paper: P, mapRect: r } = f;
  const decl = await osmand.declination({ lat: f.center.lat, lon: f.center.lon });
  const conv = UTM.convergence(f.center.lat, f.center.lon, f.zone);
  const grid = utmGrid(f);
  const date = new Date().toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
  const title = f.s.title || `Sheet ${f.center.lat.toFixed(3)}, ${f.center.lon.toFixed(3)}`;
  const ll = (la, lo) => `${Math.abs(la).toFixed(4)}°${la >= 0 ? 'N' : 'S'} ${Math.abs(lo).toFixed(4)}°${lo >= 0 ? 'E' : 'W'}`;
  const images = tiles.map((t) => `<image href="${t.r.url}" x="${n1(t.x)}" y="${n1(t.y)}" width="${n1(t.w)}" height="${n1(t.h)}" preserveAspectRatio="none"/>`).join('');
  const bottom = r.y + r.h;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${P.w}mm" height="${P.h}mm" viewBox="0 0 ${P.w} ${P.h}" font-family="Roboto, Helvetica, Arial, sans-serif">
<rect width="${P.w}" height="${P.h}" fill="#fff"/>
<defs><clipPath id="map"><rect x="${r.x}" y="${r.y}" width="${r.w}" height="${r.h}"/></clipPath></defs>
<g clip-path="url(#map)">${images}
<g fill="none" stroke="#1565c0" stroke-width="0.18" stroke-opacity="0.85">${grid.lines}</g></g>
<rect x="${r.x}" y="${r.y}" width="${r.w}" height="${r.h}" fill="none" stroke="#000" stroke-width="0.4"/>
<g font-size="2.3" fill="#1565c0">${grid.labels}</g>
<text x="${r.x}" y="9" font-size="5.2" font-weight="700">${esc(title)}</text>
<text x="${r.x}" y="14" font-size="2.6" fill="#444">1:${f.s.scale.toLocaleString('en').replace(/,/g, ' ')} · UTM zone ${f.zone}${UTM.band(f.center.lat)} · WGS84 · grid ${grid.step >= 1000 ? grid.step / 1000 + ' km' : grid.step + ' m'} · ${date}</text>
<text x="${r.x + r.w}" y="9" font-size="2.2" text-anchor="end" fill="#444">${ll(f.bbox.north, f.bbox.west)}</text>
<text x="${r.x + r.w}" y="14" font-size="2.2" text-anchor="end" fill="#444">${ll(f.bbox.south, f.bbox.east)}</text>
<g font-size="2.2">${scaleBar(f, r.x + 2, bottom + 10)}</g>
${declinationDiagram(r.x + r.w - 30, bottom + 26, decl, conv)}
<text x="${r.x}" y="${P.h - 4}" font-size="1.9" fill="#555">Map data © OpenStreetMap contributors · rendered by OsmAnd · scale true at ${f.center.lat.toFixed(2)}° · diagram angles not to scale</text>
</svg>`;
}

// ---- actions ----
async function makeSheet() {
  if (!frame) return;
  const f = computeFrame(frame.center, settings()); // latest settings, incl. the title typed after the frame was drawn
  $('make').disabled = true;
  locked = true; // the frame stays where it is while rendering
  try {
    await osmand.storage.set('settings', JSON.stringify(settings()));
    const t0 = Date.now();
    const density = f.s.dpi / 160;
    const tiles = await renderTiles(f, density, (msg) => { $('info').textContent = msg; });
    const svg = await composeSheet(f, tiles);
    sheet = { svg, f, tiles, name: `topoprint_${f.s.paper}_${f.s.scale}_${new Date().toISOString().slice(0, 10)}.svg` };
    locked = true;
    $('sheet').innerHTML = svg;
    $('resultTitle').textContent = `${f.s.paper} · 1:${f.s.scale}`;
    $('stats').textContent = `${tiles.length} tile(s), ${f.px.w}×${f.px.h} px, ${((Date.now() - t0) / 1000).toFixed(1)} s`;
    $('setup').classList.add('hidden');
    $('result').classList.remove('hidden');
    await osmand.setPanel({ height: 0.9 });
  } catch (e) {
    locked = false;
    $('info').textContent = 'Error: ' + e.message;
  } finally {
    $('make').disabled = false;
  }
}

async function inlineImages(svg) {
  const urls = [...new Set([...svg.matchAll(/href="(\/__osmand\/out\/[^"]+)"/g)].map((m) => m[1]))];
  for (const u of urls) {
    const blob = await (await fetch(u)).blob();
    const data = await new Promise((res) => { const fr = new FileReader(); fr.onload = () => res(fr.result); fr.readAsDataURL(blob); });
    svg = svg.split(`href="${u}"`).join(`href="${data}"`);
  }
  return svg;
}

let savedPath = null;
async function saveSheet() {
  const text = await inlineImages(sheet.svg);
  const r = await osmand.saveFile({ name: sheet.name, text });
  savedPath = r.path;
  osmand.toast(`Saved ${sheet.name} (${Math.round(r.size / 1024)} KB)`);
  return r.path;
}

function setPageSize(f) {
  $('page-size').textContent = `@page { size: ${f.paper.w}mm ${f.paper.h}mm; margin: 0; }`;
  document.documentElement.style.setProperty('--paper-w', f.paper.w + 'mm');
  document.documentElement.style.setProperty('--paper-h', f.paper.h + 'mm');
}

async function back() {
  locked = false;
  $('result').classList.add('hidden');
  $('setup').classList.remove('hidden');
  await osmand.setPanel({ height: 0.42 });
  showFrame();
}

// ---- wiring ----
(async () => {
  await restoreSettings();
  osmand.on('map', (state) => { map = state; showFrame(); });
  map = await osmand.getMap();
  if (Math.abs(map.rotate) > 0.5) { await osmand.setMap({ rotate: 0 }); map = await osmand.getMap(); } // sheets are north-up
  await showFrame();
  for (const id of ['paper', 'orient', 'scale', 'dpi']) $(id).addEventListener('change', () => showFrame());
  $('fit').onclick = () => fitFrame();
  $('make').onclick = () => makeSheet();
  $('close').onclick = () => osmand.close();
  $('back').onclick = () => back();
  $('print').onclick = () => { setPageSize(sheet.f); osmand.print({ title: sheet.name.replace('.svg', '') }); };
  $('save').onclick = () => saveSheet().catch((e) => osmand.toast(e.message));
  $('share').onclick = async () => {
    const path = savedPath || await saveSheet();
    osmand.share({ path, mime: 'image/svg+xml' });
  };
})().catch((e) => { $('info').textContent = 'Error: ' + e.message; });
