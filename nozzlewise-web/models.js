// Makes the sample models of the demo's Slice tab: node models.js <3DBenchy.stl> <ball.3mf>
// The shapes are the website's own (website/geo.js), but where colors meet their triangles lie along the edge. 3DBenchy is public domain.
const fs = require('fs'), zlib = require('zlib'), G = require('../website/geo.js'), OUT = 'src/wasmJsMain/resources/models/';
const { sin, cos, sqrt, max, PI } = Math, TAU = 2 * PI, INKS = ['', '4', '8', '0C', '1C'];
/** A 3MF of triangles, where each has the number of its filament. */
function write(id, name, P, tone, colors) {
  const at = new Map(), v = [], t = []; const corner = i => { const k = [0, 1, 2].map(j => +(P[3 * i + j]).toFixed(3)).join(' '); if (!at.has(k)) { at.set(k, at.size); const [x, y, z] = k.split(' '); v.push(`<vertex x="${x}" y="${y}" z="${z}"/>`); } return at.get(k); };
  for (let i = 0; i < P.length / 9; i++) { const [a, b, c] = [0, 1, 2].map(j => corner(3 * i + j)); if (a === b || b === c || a === c) continue; const q = tone ? tone(i) : 1; t.push(`<triangle v1="${a}" v2="${b}" v3="${c}"${q > 1 ? ` paint_color="${INKS[q]}"` : ''}/>`); }
  zip(id, { '3D/3dmodel.model': `<?xml version="1.0" encoding="UTF-8"?><model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02" xmlns:BambuStudio="http://schemas.bambulab.com/package/2021"><metadata name="Application">BambuStudio-01.10.00.00</metadata><resources><object id="1" type="model"><mesh><vertices>${v.join('')}</vertices><triangles>${t.join('')}</triangles></mesh></object><object id="2" type="model"><components><component objectid="1"/></components></object></resources><build><item objectid="2"/></build></model>`,
    'Metadata/model_settings.config': `<config><object id="2"><metadata key="name" value="${name}"/><metadata key="extruder" value="1"/><part id="1" subtype="normal_part"/></object></config>`, ...(colors ? { 'Metadata/project_settings.config': JSON.stringify({ filament_colour: colors }) } : {}) });
  console.log(id, t.length, 'triangles', v.length, 'corners');
}
function zip(id, files) {
  const parts = [], list = []; let at = 0;
  for (const [n, s] of Object.entries(files)) { const d = Buffer.from(s), z = zlib.deflateRawSync(d, { level: 9 }), name = Buffer.from(n), h = Buffer.alloc(26); h.writeUInt16LE(20, 0); h.writeUInt16LE(8, 4); h.writeUInt16LE(33, 8); h.writeUInt32LE(crc(d), 10); h.writeUInt32LE(z.length, 14); h.writeUInt32LE(d.length, 18); h.writeUInt16LE(name.length, 22);
    const c = Buffer.alloc(20); c.writeUInt16LE(20, 0); h.copy(c, 2, 0, 18); list.push(Buffer.concat([Buffer.from([0x50, 0x4b, 1, 2, 20, 0]), h.subarray(0, 26), (() => { const r = Buffer.alloc(14); r.writeUInt32LE(at, 10); return r; })(), name])); const all = Buffer.concat([Buffer.from([0x50, 0x4b, 3, 4]), h, name, z]); parts.push(all); at += all.length; }
  const dir = Buffer.concat(list), e = Buffer.alloc(22); e.writeUInt32LE(0x06054b50, 0); e.writeUInt16LE(list.length, 8); e.writeUInt16LE(list.length, 10); e.writeUInt32LE(dir.length, 12); e.writeUInt32LE(at, 16); fs.writeFileSync(OUT + id + '.bin', Buffer.concat([...parts, dir, e]));
}
function crc(b) { let c = -1; for (const x of b) { c ^= x; for (let k = 0; k < 8; k++) c = c >>> 1 ^ (c & 1 ? 0xEDB88320 : 0); } return ~c >>> 0; }
/** Turned on a wheel, and twisted by [twist] so stripes that wind up lie along the triangles. */
function pot({ h, r, wall, floor, A, Z, twist = 0, tone }) {
  const P = [], T = [], p = (i, j, k) => { const u = j / Z, a = i / A * TAU - twist * u, R = max(0, r(a, u) - k); return [R * cos(a), R * sin(a), u * h]; }, tri = (q, t) => { P.push(...q.flat()); T.push(t); }, quad = (a, b, c, d, t) => { tri([a, b, c], t); tri([a, c, d], t); };
  for (let i = 0; i < A; i++) {
    for (let j = 0; j < Z; j++) quad(p(i, j, 0), p(i + 1, j, 0), p(i + 1, j + 1, 0), p(i, j + 1, 0), tone ? tone(i, j) : 1);
    tri([[0, 0, 0], p(i + 1, 0, 0), p(i, 0, 0)], 1); if (!wall) { tri([[0, 0, h], p(i, Z, 0), p(i + 1, Z, 0)], tone ? tone(0, Z - 1) : 1); continue; }
    const f = Math.ceil(floor / h * Z); for (let j = f; j < Z; j++) quad(p(i, j, wall), p(i, j + 1, wall), p(i + 1, j + 1, wall), p(i + 1, j, wall), 1);
    quad(p(i, Z, 0), p(i + 1, Z, 0), p(i + 1, Z, wall), p(i, Z, wall), 1); tri([[0, 0, f / Z * h], p(i, f, wall), p(i + 1, f, wall)], 1);
  } return [P, i => T[i]];
}
const two = ['#D6262B', '#F2F2F0'];
write('planter', 'Twisted planter', ...pot({ h: 48, wall: 2.6, floor: 2.4, A: 144, Z: 48, twist: 2.1, r: (a, u) => 21 + 7 * u + 1.5 * sin(6 * (a + 2.1 * u)), tone: i => (i / 12 | 0) % 2 + 1 }), two);
write('egg', 'Striped egg', ...pot({ h: 50, A: 120, Z: 50, r: (a, u) => { const y = -.93 + 1.92 * u; return 18.5 * sqrt(max(.0004, 1 - y * y)) * (1 - .17 * y); }, tone: (i, j) => (j / 5 | 0) % 2 + 1 }), two);
for (const [id, name] of [['owl', 'Little owl'], ['hook', 'Wall hook'], ['vase', 'Ripple vase'], ['knob', 'Star knob']]) write(id, name, G.base(id).P);
const b = fs.readFileSync(process.argv[2]), n = b.readUInt32LE(80), P = new Float32Array(9 * n); for (let t = 0; t < n; t++) for (let k = 0; k < 9; k++) P[9 * t + k] = b.readFloatLE(84 + 50 * t + 12 + 4 * k); write('boat', '3DBenchy', P);
fs.copyFileSync(process.argv[3], OUT + 'ball.bin');
