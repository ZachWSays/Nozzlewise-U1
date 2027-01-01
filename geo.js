// Shapes for the demo slicer: building, turning, cutting, painting and supporting them. All of it runs in the browser.
const TAU = Math.PI * 2;
const Geo = (() => {
  const { min, max, abs, sqrt, hypot, round, floor, ceil, sin, cos } = Math;
  // ---------- building ----------
  // P: corners, F: where a stripe is (its sine decides the color), K: painted color, S: painted supports.
  const fresh = (p, f) => ({ P: Float32Array.from(p), F: f ? Float32Array.from(f) : new Float32Array(p.length / 3).fill(1.57), K: new Uint8Array(p.length / 9), S: new Uint8Array(p.length / 9) });
  function turned({ r, h, wall, floor: fl, ph }) {
    const A = 132, Z = 52, p = [], f = [], V = (i, u, k, z) => { const a = i / A * TAU, b = (i % A) / A * TAU, R = r(b, u) - k; return [max(0, R) * cos(b), max(0, R) * sin(b), z ?? u * h, ph ? ph(a, u) : 1.57]; };
    const quad = (a, b, c, d, flip) => { for (const t of flip ? [[a, c, b], [a, d, c]] : [[a, b, c], [a, c, d]]) for (const v of t) { p.push(v[0], v[1], v[2]); f.push(v[3]); } };
    const side = (k, flip, z0) => { for (let j = 0; j < Z; j++) for (let i = 0; i < A; i++) { const u = z0 + (1 - z0) * j / Z, w = z0 + (1 - z0) * (j + 1) / Z; quad(V(i, u, k), V(i + 1, u, k), V(i + 1, w, k), V(i, w, k), flip); } };
    const disc = (u, k0, flip) => { const n = 9, R = (i, s) => { const v = V(i, u, k0); return [v[0] * s, v[1] * s, v[2], v[3]]; }; for (let j = 0; j < n; j++) for (let i = 0; i < A; i++) quad(R(i, j / n), R(i, (j + 1) / n), R(i + 1, (j + 1) / n), R(i + 1, j / n), flip); };
    side(0, false, 0); disc(0, 0, true);
    if (!wall) disc(1, 0, false); else { side(wall, true, fl / h); disc(fl / h, wall, false); for (let i = 0; i < A; i++) quad(V(i, 1, wall), V(i, 1, 0), V(i + 1, 1, 0), V(i + 1, 1, wall), false); }
    return fresh(p, f);
  }
  // Any shape given as a distance, by surface nets.
  function nets(d, lo, hi, e) {
    const n = lo.map((v, i) => ceil((hi[i] - v) / e) + 1), at = (i, j, k) => i + n[0] * (j + n[1] * k), v = new Float32Array(n[0] * n[1] * n[2]), id = new Int32Array(v.length).fill(-1), q = [], p = [];
    for (let k = 0; k < n[2]; k++) for (let j = 0; j < n[1]; j++) for (let i = 0; i < n[0]; i++) v[at(i, j, k)] = d(lo[0] + i * e, lo[1] + j * e, lo[2] + k * e);
    const E = []; for (let a = 0; a < 8; a++) for (const b of [1, 2, 4]) if (!(a & b)) E.push([a, a | b]);
    for (let k = 0; k < n[2] - 1; k++) for (let j = 0; j < n[1] - 1; j++) for (let i = 0; i < n[0] - 1; i++) {
      const c = [0, 1, 2, 3, 4, 5, 6, 7].map(o => v[at(i + (o & 1), j + (o >> 1 & 1), k + (o >> 2))]); let m = 0; for (const x of c) if (x < 0) m++; if (!m || m === 8) continue;
      let s = [0, 0, 0], t = 0; for (const [a, b] of E) if (c[a] < 0 !== c[b] < 0) { const w = c[a] / (c[a] - c[b]); for (let x = 0; x < 3; x++) s[x] += (a >> x & 1) + w * ((b >> x & 1) - (a >> x & 1)); t++; }
      id[at(i, j, k)] = q.length; q.push([lo[0] + (i + s[0] / t) * e, lo[1] + (j + s[1] / t) * e, lo[2] + (k + s[2] / t) * e]);
    }
    for (let k = 1; k < n[2] - 1; k++) for (let j = 1; j < n[1] - 1; j++) for (let i = 1; i < n[0] - 1; i++) for (let x = 0; x < 3; x++) {
      const o = [i, j, k], g = [...o]; g[x]++; const a = v[at(...o)] < 0, b = v[at(...g)] < 0; if (a === b) continue;
      const y = (x + 1) % 3, z = (x + 2) % 3, w = (s, t) => { const c = [...o]; c[y] -= s; c[z] -= t; return q[id[at(...c)]]; }, Q = [w(1, 1), w(0, 1), w(0, 0), w(1, 0)]; if (!a) Q.reverse();
      p.push(...Q[0], ...Q[1], ...Q[2], ...Q[0], ...Q[2], ...Q[3]);
    }
    return fresh(p);
  }
  const ball = (x, y, z, a, b, c) => { const k = hypot(x / a, y / b, z / c); return k * (k - 1) / (hypot(x / a / a, y / b / b, z / c / c) || 1e-6); };
  const blend = (a, b, k) => { const h = max(k - abs(a - b), 0) / k; return min(a, b) - h * h * k / 4; };
  const box = (x, y, z, a, b, c, r) => { const q = [abs(x) - a + r, abs(y) - b + r, abs(z) - c + r]; return hypot(...q.map(v => max(v, 0))) + min(0, max(...q)) - r; };
  const rod = (u, v, w, r, l) => max(hypot(u, v) - r, abs(w) - l);
  const owl = (x, y, z) => {
    const X = abs(x); let d = blend(ball(x, y, z - 18, 15, 13, 19.5), ball(x, y, z - 37, 14.5, 12.5, 12), 5);
    d = blend(d, ball(X - 9.5 - (z - 46) * .18, y + 1, z - 47, 3.6, 3, 7), 3);
    d = min(d, ball(X - 14, y - 1, z - 18, 3.6, 8, 12.5));
    if (y < 0 && hypot(x / 8.5, (z - 15) / 10.5) < 1) d = min(d, ball(x, y, z - 18, 16.2, 14.4, 20.7));
    d = min(d, rod(X - 5.9, z - 38.5, y + 8, 5.5, 6), rod(X - 5.3, z - 38.5, y + 8, 2.5, 7.6), ball(x, y + 13, z - 33.2, 2.1, 3.4, 3.2), ball(X - 5.5, y + 11, z - 1.5, 4.2, 5, 3));
    return max(d, -z);
  };
  const hook = (x, y, z) => { const X = abs(x); let d = min(box(x, y, z - 3, 24, 15, 3, 1.2), blend(box(x, y, z - 21, 6.5, 8, 18, 1.5), box(x, y, z - 39, 30, 9, 4, 2.5), 4)); return max(d, -rod(X - 16, y, z, 4.5, 3.2), -rod(X - 16, y, z, 2.3, 9)); };
  const BASE = {
    planter: { name: 'Twisted planter', note: '2 colors', colors: 2, make: () => turned({ h: 40, wall: 2.6, floor: 2.4, ph: (a, u) => 3 * a + 6.3 * u, r: (a, u) => 19 + 6 * u + 1.5 * sin(6 * (a + 2.1 * u)) }) },
    owl: { name: 'Little owl', note: 'Paint it yourself', colors: 1, make: () => nets(owl, [-20.4, -18.4, -.913], [20.5, 15, 56], .78) },
    hook: { name: 'Wall hook', note: 'Needs supports', colors: 1, bore: { at: [[-16, 0], [16, 0]], z: 3.2, r: 4.5, s: 2.3 }, make: () => nets(hook, [-32.37, -17.37, -.913], [32.5, 17.4, 45], .83) },
    egg: { name: 'Striped egg', note: '2 colors, needs supports', colors: 2, make: () => turned({ h: 50, ph: (a, u) => 25 * u + .4, r: (a, u) => { const y = -.93 + 1.92 * u; return 18.5 * sqrt(max(.0004, 1 - y * y)) * (1 - .17 * y); } }) },
    vase: { name: 'Ripple vase', note: '1 color', colors: 1, make: () => turned({ h: 78, wall: 1.7, floor: 2, r: (a, u) => 17 + 5.5 * sin(u * 5.2 + .5) + 1.3 * cos(12 * a + 5 * u) }) },
    knob: { name: 'Star knob', note: '1 color', colors: 1, make: () => turned({ h: 17, r: (a, u) => { const e = max(0, u - .82) / .18, b = max(0, .08 - u) / .08; return 20 + 2.8 * cos(5 * a) - 3 * e * e - b; } }) },
  };
  const made = {};
  const copy = m => ({ P: m.P, F: m.F, K: m.K.slice(), S: m.S.slice(), W: m.W });
  const base = id => { const m = made[id] ||= BASE[id].make(); weld(m); return copy(m); };

  // ---------- which corners are the same ----------
  function weld(m) {
    if (m.W) return m.W; const P = m.P, n = P.length / 3, W = new Uint32Array(n), all = new Map(); let c = 0;
    for (let i = 0; i < n; i++) { const k = (round(P[i * 3] * 200) + 65536) * 2 ** 34 + (round(P[i * 3 + 1] * 200) + 65536) * 2 ** 17 + round(P[i * 3 + 2] * 200) + 65536; let w = all.get(k); if (w === undefined) all.set(k, w = c++); W[i] = w; }
    m.count = c; return (m.W = W);
  }
  const I3 = [1, 0, 0, 0, 1, 0, 0, 0, 1];
  const mul = (a, b) => I3.map((_, i) => { const r = floor(i / 3) * 3, c = i % 3; return a[r] * b[c] + a[r + 1] * b[c + 3] + a[r + 2] * b[c + 6]; });
  const det = m => m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]);
  const about = (ax, deg) => { const a = deg * Math.PI / 180, c = cos(a), s = sin(a); return ax === 0 ? [1, 0, 0, 0, c, -s, 0, s, c] : ax === 1 ? [c, 0, s, 0, 1, 0, -s, 0, c] : [c, -s, 0, s, c, 0, 0, 0, 1]; };
  const faces = P => { const n = P.length / 9, N = new Float32Array(n * 3), A = new Float32Array(n); for (let t = 0; t < n; t++) { const o = t * 9, ux = P[o + 3] - P[o], uy = P[o + 4] - P[o + 1], uz = P[o + 5] - P[o + 2], vx = P[o + 6] - P[o], vy = P[o + 7] - P[o + 1], vz = P[o + 8] - P[o + 2], x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx, l = hypot(x, y, z) || 1; N[t * 3] = x / l; N[t * 3 + 1] = y / l; N[t * 3 + 2] = z / l; A[t] = l / 2; } return [N, A]; };
  // The mesh as it stands on the bed: turned, sized, its middle over zero and its lowest point on the bed.
  function place(m, M) {
    const W = weld(m), n = m.P.length / 3, P = new Float32Array(n * 3), lo = [1e9, 1e9, 1e9], hi = [-1e9, -1e9, -1e9], flip = det(M) < 0;
    for (let i = 0; i < n; i++) { const s = flip && i % 3 ? i - i % 3 + 3 - i % 3 : i, x = m.P[s * 3], y = m.P[s * 3 + 1], z = m.P[s * 3 + 2]; for (let r = 0; r < 3; r++) { const v = M[r * 3] * x + M[r * 3 + 1] * y + M[r * 3 + 2] * z; P[i * 3 + r] = v; if (v < lo[r]) lo[r] = v; if (v > hi[r]) hi[r] = v; } }
    const off = [-(lo[0] + hi[0]) / 2, -(lo[1] + hi[1]) / 2, -lo[2]]; for (let i = 0; i < n * 3; i++) P[i] += off[i % 3];
    const size = lo.map((v, i) => hi[i] - v), F = new Float32Array(n), w = new Uint32Array(n); for (let i = 0; i < n; i++) { const s = flip && i % 3 ? i - i % 3 + 3 - i % 3 : i; F[i] = m.F[s]; w[i] = W[s]; }
    const [fn, area] = faces(P), g = { P, F, W: w, fn, area, size, K: m.K, S: m.S, M, off };
    // Soft edges look round, sharp ones stay sharp.
    const c = m.count || (m.count = W.reduce((a, b) => max(a, b), 0) + 1), head = new Int32Array(c).fill(-1), next = new Int32Array(n), N = (g.N = new Float32Array(n * 3));
    for (let i = 0; i < n; i++) { next[i] = head[w[i]]; head[w[i]] = i; }
    for (let i = 0; i < n; i++) { const t = (i / 3 | 0) * 3; let x = 0, y = 0, z = 0; for (let j = head[w[i]]; j >= 0; j = next[j]) { const u = (j / 3 | 0) * 3; if (fn[t] * fn[u] + fn[t + 1] * fn[u + 1] + fn[t + 2] * fn[u + 2] > .72) { const a = area[u / 3]; x += fn[u] * a; y += fn[u + 1] * a; z += fn[u + 2] * a; } } const l = hypot(x, y, z) || 1; N[i * 3] = x / l; N[i * 3 + 1] = y / l; N[i * 3 + 2] = z / l; }
    let vol = 0, skin = 0; for (let t = 0; t < n / 3; t++) { const o = t * 9; vol += (P[o] * fn[t * 3] + P[o + 1] * fn[t * 3 + 1] + P[o + 2] * fn[t * 3 + 2]) * area[t] / 3; skin += area[t]; } g.vol = abs(vol); g.skin = skin;
    g.reach = Array.from({ length: 24 }, (_, k) => { const a = k / 24 * TAU, x = cos(a), y = sin(a); let m = 0; for (let i = 0; i < n; i++) m = max(m, P[i * 3] * x + P[i * 3 + 1] * y); return m; });
    return g;
  }
  // How far two things are apart, seen from above.
  const gap = (a, pa, b, pb) => { let best = -1e9; for (let k = 0; k < 24; k++) { const t = k / 24 * TAU; best = max(best, (pb[0] - pa[0]) * cos(t) + (pb[1] - pa[1]) * sin(t) - a[k] - b[(k + 12) % 24]); } return best; };
  const rect = (w, d) => Array.from({ length: 24 }, (_, k) => abs(cos(k / 24 * TAU)) * w / 2 + abs(sin(k / 24 * TAU)) * d / 2);

  // ---------- layers ----------
  function section(g, z, ax = 2) {
    const P = g.P, n = P.length / 9, a = (ax + 1) % 3, b = (ax + 2) % 3, out = [];
    for (let t = 0; t < n; t++) {
      const o = t * 9, h0 = P[o + ax] - z, h1 = P[o + 3 + ax] - z, h2 = P[o + 6 + ax] - z; if (h0 < 0 === h1 < 0 && h1 < 0 === h2 < 0) continue;
      const q = []; for (const [i, j, u, v] of [[0, 3, h0, h1], [3, 6, h1, h2], [6, 0, h2, h0]]) if (u < 0 !== v < 0) { const k = u / (u - v); q.push(P[o + i + a] + k * (P[o + j + a] - P[o + i + a]), P[o + i + b] + k * (P[o + j + b] - P[o + i + b])); }
      out.push(q[0], q[1], q[2], q[3], t);
    }
    return out;
  }
  // Fills what is inside the lines, row by row, in a picture of w by h.
  function inside(segs, w, h, x0, y0, s) {
    const rows = Array.from({ length: h }, () => []), out = new Uint8Array(w * h);
    for (let i = 0; i < segs.length; i += 5) { let ax = segs[i], ay = (segs[i + 1] - y0) * s, bx = segs[i + 2], by = (segs[i + 3] - y0) * s; if (ay > by) [ax, ay, bx, by] = [bx, by, ax, ay]; for (let y = max(0, ceil(ay - .5)); y < h && y + .5 < by; y++) rows[y].push((ax + (bx - ax) * (y + .5 - ay) / (by - ay) - x0) * s); }
    rows.forEach((r, y) => { r.sort((a, b) => a - b); for (let i = 0; i + 1 < r.length; i += 2) out.fill(1, y * w + max(0, round(r[i])), y * w + min(w, max(0, round(r[i + 1])))); });
    return out;
  }
  const isIn = (segs, x, y) => { let c = false; for (let i = 0; i < segs.length; i += 5) { const ay = segs[i + 1], by = segs[i + 3]; if (ay > y !== by > y && x < segs[i] + (segs[i + 2] - segs[i]) * (y - ay) / (by - ay)) c = !c; } return c; };
  const room = (segs, x, y) => { let m = 1e9; for (let i = 0; i < segs.length; i += 5) { const dx = segs[i + 2] - segs[i], dy = segs[i + 3] - segs[i + 1], t = max(0, min(1, ((x - segs[i]) * dx + (y - segs[i + 1]) * dy) / (dx * dx + dy * dy || 1))); m = min(m, hypot(x - segs[i] - t * dx, y - segs[i + 1] - t * dy)); } return m; };

  // ---------- cutting ----------
  const pinRoom = (segs, r) => { let x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9; for (let i = 0; i < segs.length; i += 5) { x0 = min(x0, segs[i]); x1 = max(x1, segs[i]); y0 = min(y0, segs[i + 1]); y1 = max(y1, segs[i + 1]); } const all = [], n = 23; for (let i = 0; i <= n; i++) for (let j = 0; j <= n; j++) { const x = x0 + (x1 - x0) * i / n, y = y0 + (y1 - y0) * j / n; if (isIn(segs, x, y)) { const d = room(segs, x, y); if (d >= r + 1.2) all.push([x, y, d]); } } return all; };
  function pinSpots(segs, r, count) { const all = pinRoom(segs, r), got = []; while (got.length < count && all.length) { let best, far = -1; for (const p of all) { const d = got.length ? min(...got.map(q => hypot(p[0] - q[0], p[1] - q[1]))) : -p[2] + 1e3 + hypot(p[0], p[1]) * 2; if (d > far) { far = d; best = p; } } if (got.length && far < 2 * r + 2) break; got.push(best); } return got.map(p => [p[0], p[1]]); }
  function cut(g, ax, at, high, pins) {
    const a = (ax + 1) % 3, b = (ax + 2) % 3, p = [], f = [], K = [], S = [], sg = high ? 1 : -1;
    const tri = (v, k, s) => { for (const c of v) { p.push(c[0], c[1], c[2]); f.push(c[3] ?? 1.57); } K.push(k); S.push(s); };
    for (let t = 0; t < g.K.length; t++) {
      const v = [0, 1, 2].map(i => { const o = t * 9 + i * 3; return [g.P[o], g.P[o + 1], g.P[o + 2], g.F[t * 3 + i]]; }), q = [];
      for (let i = 0; i < 3; i++) { const c = v[i], d = v[(i + 1) % 3], h = (c[ax] - at) * sg, e = (d[ax] - at) * sg; if (h >= 0) q.push(c); if (h >= 0 !== e >= 0) { const k = h / (h - e), x = c.map((u, j) => u + k * (d[j] - u)); x[ax] = at; q.push(x); } }
      for (let i = 1; i + 1 < q.length; i++) tri([q[0], q[i], q[i + 1]], g.K[t], g.S[t]);
    }
    const ring = pins ? Array.from({ length: 24 }, (_, i) => [cos(i / 24 * TAU), sin(i / 24 * TAU)]) : [], segs = section(g, at + 1e-4, ax), P3 = (x, y, z) => { const v = [0, 0, 0]; v[a] = x; v[b] = y; v[ax] = z; return v; };
    const lid = (l, z, up) => { // Strips between two heights, so that holes stay open.
      const ys = []; for (let i = 0; i < l.length; i += 5) ys.push(l[i + 1], l[i + 3]); ys.sort((x, y) => x - y); let y0 = ys[0];
      const big = (A, B, C, n) => { const e = [[A, B, C], [B, C, A], [C, A, B]].map(t => [hypot(t[0][0] - t[1][0], t[0][1] - t[1][1]), t]).sort((x, y) => y[0] - x[0])[0]; if (e[0] < 2.5 || n > 9) { const t = [A, B, C].map(q => P3(q[0], q[1], z)), c = (B[0] - A[0]) * (C[1] - A[1]) - (B[1] - A[1]) * (C[0] - A[0]); if (abs(c) > 1e-5) tri(c > 0 === up ? t : [t[0], t[2], t[1]], 0, 0); return; } const [x, y, o] = e[1], m = [(x[0] + y[0]) / 2, (x[1] + y[1]) / 2]; big(x, m, o, n + 1); big(m, y, o, n + 1); };
      for (const y1 of ys) { if (y1 - y0 < .02) continue; const c = [], ym = (y0 + y1) / 2; for (let i = 0; i < l.length; i += 5) { const p0 = l[i + 1], p1 = l[i + 3]; if (p0 > ym === p1 > ym) continue; const X = y => l[i] + (l[i + 2] - l[i]) * (y - p0) / (p1 - p0); c.push([X(y0), X(y1), X(ym)]); } c.sort((x, y) => x[2] - y[2]); for (let i = 0; i + 1 < c.length; i += 2) { const A = [c[i][0], y0], B = [c[i + 1][0], y0], C = [c[i + 1][1], y1], D = [c[i][1], y1]; big(A, B, C, 0); big(A, C, D, 0); } y0 = y1; }
    };
    const all = [...segs];
    if (pins) for (const [x, y] of pins.at) {
      const r = pins.r, z = at + (pins.hole ? sg : -sg) * pins.deep, c = ring.map(([u, v]) => [x + u * r, y + v * r]); const end = [];
      c.forEach((q, i) => { const w = c[(i + 1) % 24]; all.push(...q, ...w, 0); end.push(...q, ...w, 0); const t = [P3(...q, at), P3(...w, at), P3(...w, z), P3(...q, z)], out = (z > at) !== !!pins.hole; tri(out ? [t[0], t[1], t[2]] : [t[0], t[2], t[1]], 0, 0); tri(out ? [t[0], t[2], t[3]] : [t[0], t[3], t[2]], 0, 0); });
      lid(end, z, pins.hole ? !high : !high);
    }
    lid(all, at, !high);
    return { P: Float32Array.from(p), F: Float32Array.from(f), K: Uint8Array.from(K), S: Uint8Array.from(S) };
  }
  const peg = (r, l) => turned({ h: l, r: () => r });

  // ---------- turning by a face ----------
  const down = n => { const l = hypot(...n), [x, y, z] = n.map(v => v / l); if (z < -.9999) return I3; if (z > .9999) return about(0, 180); const ax = [-y, x, 0], s = hypot(x, y), c = -z, [u, v] = [ax[0] / s, ax[1] / s], k = 1 - c; return [c + u * u * k, u * v * k, v * s, u * v * k, c + v * v * k, -u * s, -v * s, u * s, c]; };
  function flat(g) {
    const sums = new Map(); for (let t = 0; t < g.area.length; t++) { const n = [0, 1, 2].map(i => round(g.fn[t * 3 + i] * 12) / 12), k = n.join(), o = sums.get(k) || [0, 0, 0, 0]; for (let i = 0; i < 3; i++) o[i] += g.fn[t * 3 + i] * g.area[t]; o[3] += g.area[t]; sums.set(k, o); }
    let best = null, most = 0; const now = [0, 0, -1, 0];
    for (const n of [now, ...[...sums.values()].sort((a, b) => b[3] - a[3]).slice(0, 14)]) { const l = hypot(n[0], n[1], n[2]), d = n.slice(0, 3).map(v => v / l); let far = -1e9, a = 0; for (let i = 0; i < g.P.length; i += 3) far = max(far, g.P[i] * d[0] + g.P[i + 1] * d[1] + g.P[i + 2] * d[2]); for (let t = 0; t < g.area.length; t++) { const o = t * 9; if (g.fn[t * 3] * d[0] + g.fn[t * 3 + 1] * d[1] + g.fn[t * 3 + 2] * d[2] > .97 && far - g.P[o] * d[0] - g.P[o + 1] * d[1] - g.P[o + 2] * d[2] < .5) a += g.area[t]; } if (a > most * 1.05) { most = a; best = d; } }
    return best && best[2] > -.999 ? down(best) : null;
  }

  // ---------- pointing and painting ----------
  function hit(g, o, d) {
    const P = g.P; let best = 1e9, at = -1;
    for (let t = 0, n = P.length; t < n; t += 9) {
      const ax = P[t], ay = P[t + 1], az = P[t + 2], e1 = P[t + 3] - ax, e2 = P[t + 4] - ay, e3 = P[t + 5] - az, f1 = P[t + 6] - ax, f2 = P[t + 7] - ay, f3 = P[t + 8] - az, hx = d[1] * f3 - d[2] * f2, hy = d[2] * f1 - d[0] * f3, hz = d[0] * f2 - d[1] * f1, a = e1 * hx + e2 * hy + e3 * hz; if (a < 1e-9) continue;
      const sx = o[0] - ax, sy = o[1] - ay, sz = o[2] - az, u = (sx * hx + sy * hy + sz * hz) / a; if (u < 0 || u > 1) continue; const qx = sy * e3 - sz * e2, qy = sz * e1 - sx * e3, qz = sx * e2 - sy * e1, v = (d[0] * qx + d[1] * qy + d[2] * qz) / a; if (v < 0 || u + v > 1) continue; const r = (f1 * qx + f2 * qy + f3 * qz) / a; if (r > 0 && r < best) { best = r; at = t / 9; }
    }
    return at < 0 ? null : { t: at, d: best, p: o.map((v, i) => v + d[i] * best) };
  }
  function near(g, h, r) { const out = [], P = g.P, n = h.t * 3; for (let t = 0; t < g.area.length; t++) { const o = t * 9; if (hypot((P[o] + P[o + 3] + P[o + 6]) / 3 - h.p[0], (P[o + 1] + P[o + 4] + P[o + 7]) / 3 - h.p[1], (P[o + 2] + P[o + 5] + P[o + 8]) / 3 - h.p[2]) < r && g.fn[t * 3] * g.fn[n] + g.fn[t * 3 + 1] * g.fn[n + 1] + g.fn[t * 3 + 2] * g.fn[n + 2] > -.2) out.push(t); } return out.length ? out : [h.t]; }
  function spread(g, t0, deg) {
    if (!g.next) { const e = new Map(), n = g.area.length, c = 2 ** 22; g.next = new Int32Array(n * 3).fill(-1); for (let t = 0; t < n; t++) for (let i = 0; i < 3; i++) { const a = g.W[t * 3 + i], b = g.W[t * 3 + (i + 1) % 3], k = min(a, b) * c + max(a, b), o = e.get(k); if (o === undefined) e.set(k, t * 3 + i); else { g.next[t * 3 + i] = o / 3 | 0; g.next[o] = t; } } }
    const lim = cos(deg * Math.PI / 180), seen = new Uint8Array(g.area.length), q = [t0]; seen[t0] = 1;
    for (let i = 0; i < q.length; i++) for (let k = 0; k < 3; k++) { const t = q[i], u = g.next[t * 3 + k]; if (u < 0 || seen[u]) continue; if (g.fn[t * 3] * g.fn[u * 3] + g.fn[t * 3 + 1] * g.fn[u * 3 + 1] + g.fn[t * 3 + 2] * g.fn[u * 3 + 2] >= lim) { seen[u] = 1; q.push(u); } }
    return q;
  }

  // ---------- supports ----------
  // Straight up through every spot of a grid: what hangs over air, and what it would stand on.
  function hanging(g, { angle = 0, only = false, bed = false, step = 3, bore }) {
    const a = (angle || 30) * Math.PI / 180, lim = cos(a), P = g.P, [w, d] = g.size, cols = new Map(), x0 = -floor(w / 2 / step) * step, y0 = -floor(d / 2 / step) * step, want = only && g.S.includes(1);
    for (let t = 0; t < g.area.length; t++) {
      const o = t * 9, nz = g.fn[t * 3 + 2]; if (abs(nz) < 1e-3) continue; const X = [P[o], P[o + 3], P[o + 6]], Y = [P[o + 1], P[o + 4], P[o + 7]];
      for (let i = ceil((min(...X) - x0) / step - .01); i * step + x0 <= max(...X); i++) for (let j = ceil((min(...Y) - y0) / step - .01); j * step + y0 <= max(...Y); j++) { const x = i * step + x0 + .017, y = j * step + y0 + .011, D = (Y[1] - Y[2]) * (X[0] - X[2]) + (X[2] - X[1]) * (Y[0] - Y[2]), u = ((Y[1] - Y[2]) * (x - X[2]) + (X[2] - X[1]) * (y - Y[2])) / D, v = ((Y[2] - Y[0]) * (x - X[2]) + (X[0] - X[2]) * (y - Y[2])) / D; if (u < 0 || v < 0 || u + v > 1) continue; const z = u * P[o + 2] + v * P[o + 5] + (1 - u - v) * P[o + 8], k = i * 1000 + j; (cols.get(k) || cols.set(k, { x, y, l: [] }).get(k)).l.push([z, nz, g.S[t]]); }
    }
    const out = []; for (const c of cols.values()) { c.l.sort((p, q) => p[0] - q[0]); let from = 0; for (const [z, nz, s] of c.l) { if (nz > 0) { from = z; continue; } if (z < .7 || z - from < .5) continue; if (s === 2 || (want ? s !== 1 : s !== 1 && -nz < lim)) continue; if (bed && from > 0) continue; if (bore && bore.at.some(q => hypot(c.x - q[0], c.y - q[1]) < bore.r + .2) && z < bore.z + 1 && want) continue; out.push([c.x, c.y, from, z]); } }
    return out;
  }
  // Everything that isn't a model: bars, plates and posts in one mesh, with the color number of each.
  const Bits = () => { const v = []; return { v,
    bar(x, y, z, a, b, c, k) { for (const ax of [0, 1, 2]) for (const s of [-1, 1]) { const h = [a / 2, b / 2, c / 2], o = [x, y, z], q = (i, j) => { const p = [0, 0, 0], n = [0, 0, 0]; p[ax] = o[ax] + s * h[ax]; p[(ax + 1) % 3] = o[(ax + 1) % 3] + i * h[(ax + 1) % 3]; p[(ax + 2) % 3] = o[(ax + 2) % 3] + j * h[(ax + 2) % 3]; n[ax] = s; v.push(...p, ...n, 1.57, k, 0); }; q(-1, -1); q(1, -1); q(1, 1); q(-1, -1); q(1, 1); q(-1, 1); } },
    post(p, q, r0, r1, k, N = 7) { const R = (c, r, t) => [c[0] + r * cos(t), c[1] + r * sin(t), c[2]]; for (let i = 0; i < N; i++) { const a = i / N * TAU, b = (i + 1) / N * TAU, e = [[R(p, r0, a), a], [R(p, r0, b), b], [R(q, r1, b), b], [R(q, r1, a), a]]; for (const j of [0, 1, 2, 0, 2, 3]) v.push(...e[j][0], cos(e[j][1]), sin(e[j][1]), .1, 1.57, k, 0); } } }; };
  function supports(g, o, tree, touch) {
    const l = hanging(g, { ...o, step: tree ? 3.4 : 2.6 }), b = Bits(), air = touch ? .05 : .25;
    for (const [x, y, , z] of l) b.bar(x, y, z - air - .35, tree ? 2.6 : 2.5, tree ? 2.6 : 2.5, .7, 1);
    if (!tree) for (const [x, y, f, z] of l) { const h = z - air - .7 - f; if (h > 0) b.bar(x, y, f + h / 2, 2.62, .5, h, 0); }
    else { const c = new Map(); for (const p of l) { const k = round(p[0] / 13) + ',' + round(p[1] / 13) + ',' + round(p[2] / 20); (c.get(k) || c.set(k, []).get(k)).push(p); }
      for (const ps of c.values()) { const mx = ps.reduce((s, p) => s + p[0], 0) / ps.length, my = ps.reduce((s, p) => s + p[1], 0) / ps.length, m = ps.reduce((a, p) => hypot(p[0] - mx, p[1] - my) < hypot(a[0] - mx, a[1] - my) ? p : a), far = max(...ps.map(p => hypot(p[0] - m[0], p[1] - m[1]))), top = min(...ps.map(p => p[3])), h = max(m[2] + .2, top - .7 - far * 1.1); b.post([m[0], m[1], m[2]], [m[0], m[1], h], 2.3, 1.4, 0, 10); for (const p of ps) b.post([m[0], m[1], h - .2], [p[0], p[1], p[3] - air - .6], 1.1, .7, 0); } }
    return { v: b.v, n: l.length };
  }
  return { BASE, base, copy, place, section, inside, isIn, room, pinSpots, cut, peg, flat, down, about, mul, det, I3, hit, near, spread, hanging, supports, Bits, gap, rect };
})();
if (typeof module !== 'undefined') module.exports = Geo;
