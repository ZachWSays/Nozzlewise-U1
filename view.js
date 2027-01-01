// The 3D view in the demo phone. It draws a plate of shapes from geo.js, whole or up to a layer.
const View = (() => {
  const canvas = document.createElement('canvas');
  canvas.className = 'gl'; canvas.setAttribute('role', 'img'); canvas.setAttribute('aria-label', '3D view of the plate. Drag sideways to turn it.');
  const gl = canvas.getContext('webgl2', { antialias: true, alpha: true, premultipliedAlpha: false });
  const none = () => {}; if (!gl) return { ok: false, canvas, mount: none, draw: none, thumb: () => '', set: none, fit: none, frame: none, hands: none };

  const VS = `#version 300 es
  in vec3 pos; in vec3 nor; in vec3 tag; uniform mat4 cam; uniform vec3 off, scl; out vec3 n, w, q; out float f; flat out int k, m;
  void main(){ n=nor; q=pos; f=tag.x; k=int(tag.y+.5); m=int(tag.z+.5); w=pos*scl+off; gl_Position=cam*vec4(w,1.); }`;
  const FS = `#version 300 es
  precision highp float; in vec3 n, w, q; in float f; flat in int k, m; out vec4 o;
  uniform int mode, two, ridges, pattern, marks, kinds, vase, axis; uniform vec3 pal[72], avg[12], tint; uniform int many[12];
  uniform float cut, lay, fill, ghost, fuzzy, at; uniform vec3 line; uniform vec4 area; uniform sampler2D ink, how;
  float ln(float v, float s, float t){ float g=abs(fract(v/s+.5)-.5)*s; return 1.-smoothstep(t*.5, t*.5+fwidth(v)*1.1, g); }
  float hash(vec2 p){ return fract(sin(dot(p,vec2(12.9898,78.233)))*43758.5453); }
  vec3 color(int s){ s=clamp(s,0,11); float l=w.z/lay, v=fwidth(l); return mix(pal[s*6+int(mod(floor(l-.01),float(many[s])))], avg[s], ridges==1?smoothstep(.25,.7,v):1.); }
  float tri(vec2 p, float s, float t, vec3 by){ return max(max(ln(p.x+by.x,s,t),ln(p.x*.5+p.y*.866+by.y,s,t)),ln(p.x*.5-p.y*.866+by.z,s,t)); }
  float pat(vec2 p, float s, float t){
    float L=floor(w.z/lay+.5), odd=mod(L,2.);
    if(pattern==0||pattern==6){ vec3 g=vec3(p,pattern==6?w.z*.45:w.z)*6.283/(s*1.6); float v=sin(g.x)*cos(g.y)+sin(g.y)*cos(g.z)+sin(g.z)*cos(g.x); return 1.-smoothstep(0.,fwidth(v)*1.2+6.283/(s*1.6)*t*.6,abs(v)); }
    if(pattern==1) return max(ln(p.x+p.y,s*1.41,t),ln(p.x-p.y,s*1.41,t));
    if(pattern==2||pattern==9){ if(pattern==9) s*=1.+.25*sin(w.z*.9); vec2 r=vec2(1.,1.732),h=r*.5,z=p/(s*1.3),A=mod(z,r)-h,B=mod(z-h,r)-h,g=dot(A,A)<dot(B,B)?A:B; g=abs(g); float e=(.5-max(dot(g,vec2(.5,.866)),g.x))*s*1.3; return 1.-smoothstep(t*.5,t*.5+fwidth(p.x)*1.4,e); }
    if(pattern==3) return odd<.5?ln(p.x+p.y,s*.9,t):ln(p.x-p.y,s*.9,t);
    if(pattern==4) return tri(p,s*1.6,t,vec3(w.z*.7,w.z*.7,w.z*.7));
    if(pattern==5) return tri(p,s*1.6,t,vec3(0.));
    if(pattern==7) return tri(p,s*1.8,t,vec3(0.,s*.9,0.));
    if(pattern==8) return ln(p.x+p.y+sin(p.y*.8)*.6,s*.9,t);
    return 0.;
  }
  void main(){
    if(mode==3){ vec2 g=w.xy; float a=max(ln(g.x,10.,.25),ln(g.y,10.,.25)); if(max(abs(g.x),abs(g.y))>134.5) a=1.; o=vec4(line,a*.3*(1.-smoothstep(60.,170.,length(g-area.xy)))); return; }
    if(ghost>0.&&mode==0){ if(w.z<=cut) discard; } else if(mode!=2 && w.z>cut+.02) discard;
    vec3 N=normalize(n), c;
    if(mode==2) c=pal[0]; else if(mode==4) c=color(k); else c=color(k>0?k-1:(two==0||sin(f)>0.?0:1));
    if(mode==4&&kinds==1) c=vec3(.25,.7,.4);
    if(mode==0&&kinds==1) c=vec3(.96,.56,.16);
    if(mode==1){
      vec2 uv=(w.xy-off2)/area.zw; 
      vec4 a=texture(ink,uv), h=texture(how,uv); if(a.a<.5) discard; c=a.rgb; N=vec3(0.,0.,1.);
      if(h.r>.5){ c=kinds==1?(h.g>.9?vec3(.96,.56,.16):vec3(.97,.82,.3)):c; c*=.76+.24*smoothstep(.1,.5,h.b); }
      else if(vase==1&&h.g<.5) discard;
      else if(h.g>.5){ float L=mod(floor(w.z/lay+.5),2.); if(kinds==1) c=vec3(.85,.3,.3); c*=.84+.16*ln(L<.5?w.x+w.y:w.x-w.y,1.25,.66); }
      else { float s=max(1.2,.9/max(fill,.02)), v=pattern==10?h.b:pat(w.xy,s,.62); if(fill<=0.) discard; if(fill>=1.) v=1.; if(kinds==1) c=vec3(.66,.2,.2); c=mix(c*.3,c,v); }
    }
    if(marks==1&&mode==0){ c=mix(c,vec3(.75),.35); if(m==1) c=vec3(.2,.5,1.); if(m==2) c=vec3(.95,.25,.2); }
    if(ridges==1 && mode!=1){ float l=w.z/lay, v=fwidth(l); if(v<.75) N=normalize(N+vec3(0.,0.,(fract(l)-.5)*1.1*(1.-v))); }
    if(fuzzy>0. && mode==0 && abs(N.z)<.8) N=normalize(N+(vec3(hash(floor(vec2(atan(q.y,q.x)*70.,w.z*3.))),hash(floor(vec2(atan(q.y,q.x)*70.+9.,w.z*3.))),.5)-.5)*1.1);
    if(mode==0) c=mix(c,vec3(.9,.16,.12),tint.x);
    float l=.50+.52*max(dot(N,normalize(vec3(-.45,-.75,.75))),0.)+.12*max(dot(N,vec3(.8,.3,.2)),0.); c*=l;
    if(axis>=0&&mode==0){ float e=abs(q[axis]-at); c=mix(mix(c,vec3(.62),.55),vec3(.95,.2,.12),1.-smoothstep(.25,.5,e)); }
    o=vec4(c, ghost>0.?ghost:1.);
  }`.replace('uniform vec4 area;', 'uniform vec4 area; uniform vec2 off2;');
  const sh = (t, s) => { const x = gl.createShader(t); gl.shaderSource(x, s); gl.compileShader(x); if (!gl.getShaderParameter(x, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(x)); return x; };
  const pr = gl.createProgram(); gl.attachShader(pr, sh(gl.VERTEX_SHADER, VS)); gl.attachShader(pr, sh(gl.FRAGMENT_SHADER, FS));
  ['pos', 'nor', 'tag'].forEach((n, i) => gl.bindAttribLocation(pr, i, n)); gl.linkProgram(pr); gl.useProgram(pr);
  const U = new Proxy({}, { get: (o, k) => (k in o ? o[k] : (o[k] = gl.getUniformLocation(pr, k))) }); gl.uniform1i(U.ink, 0); gl.uniform1i(U.how, 1);
  const mesh = (data, m) => { m ||= { v: gl.createVertexArray(), b: gl.createBuffer() }; gl.bindVertexArray(m.v); gl.bindBuffer(gl.ARRAY_BUFFER, m.b); gl.bufferData(gl.ARRAY_BUFFER, data instanceof Float32Array ? data : new Float32Array(data), gl.DYNAMIC_DRAW); for (let i = 0; i < 3; i++) { gl.enableVertexAttribArray(i); gl.vertexAttribPointer(i, 3, gl.FLOAT, false, 36, i * 12); } m.n = data.length / 9; return m; };
  const drop = m => { if (m) { gl.deleteBuffer(m.b); gl.deleteVertexArray(m.v); } };
  const show = m => { gl.bindVertexArray(m.v); gl.drawArrays(gl.TRIANGLES, 0, m.n); };
  const one = f => { const b = Geo.Bits(); f(b); return mesh(b.v); };
  const BOX = one(b => b.bar(0, 0, 0, 1, 1, 1, 0)), TIP = one(b => b.post([0, 0, 0], [0, 0, 1], .12, 1, 0, 18));
  const DISC = mesh(Array.from({ length: 24 }, (_, i) => [[0, 0], [i, 1], [i + 1, 1]].flatMap(([t, r]) => [r * Math.cos(t / 24 * TAU), 0, r * Math.sin(t / 24 * TAU), 0, -1, .4, 0, 0, 0])).flat());
  const sheet = (x0, y0, x1, y1, z) => [[x0, y0], [x1, y0], [x1, y1], [x0, y0], [x1, y1], [x0, y1]].flatMap(([x, y]) => [x, y, z, 0, 0, 1, 1.57, 0, 0]);
  const BED = mesh(sheet(-135, -135, 135, 135, 0)), CAP = mesh(sheet(0, 0, 1, 1, 0));

  // Each shape gets its buffer once; paint only changes the last numbers.
  function ready(g) {
    if (g.gl && g.gl.p === g.v) return g.gl; const n = g.P.length / 3, d = new Float32Array(n * 9);
    for (let i = 0; i < n; i++) { const t = i / 3 | 0, o = i * 9, s = i * 3; d[o] = g.P[s]; d[o + 1] = g.P[s + 1]; d[o + 2] = g.P[s + 2]; d[o + 3] = g.N[s]; d[o + 4] = g.N[s + 1]; d[o + 5] = g.N[s + 2]; d[o + 6] = g.F[i]; d[o + 7] = g.K[t]; d[o + 8] = g.S[t]; }
    g.gl = mesh(d, g.gl); g.gl.p = g.v; if (!kept.includes(g)) kept.push(g); while (kept.length > 24) { const old = kept.shift(); drop(old.gl); old.gl = null; } return g.gl;
  }
  const kept = [], bits = new Map();
  const loose = b => { let m = bits.get(b); if (!m) { m = mesh(b); bits.set(b, m); if (bits.size > 16) { const [k, v] = bits.entries().next().value; drop(v); bits.delete(k); } } return m; };

  // What a layer looks like from above, drawn into two pictures: its colors, and what is wall and what is inside.
  const caps = new Map(), ca = document.createElement('canvas'), cb = document.createElement('canvas'), cm = document.createElement('canvas'), xa = ca.getContext('2d', { willReadFrequently: true }), xb = cb.getContext('2d', { willReadFrequently: true }), xm = cm.getContext('2d');
  const css = c => `rgb(${c.map(v => Math.round(v * 255))})`;
  function cap(g, z, S, pal) {
    const key = [g.id, g.v, z.toFixed(2), S.h, S.walls, S.top, S.bottom, S.vase, S.pattern === 10 ? S.fill : '', S.bore, pal.map(p => p.list.join()).join('|')].join(';'); let c = caps.get(key); if (c) { caps.delete(key); caps.set(key, c); return c; }
    const [w, d, h] = g.size, s = Math.min(8, 620 / Math.max(w, d)), x0 = -w / 2 - .5, y0 = -d / 2 - .5, W = Math.ceil((w + 1) * s), H = Math.ceil((d + 1) * s), Z = Math.max(.01, Math.min(h - .01, z - .01)), sg = Geo.section(g, Z), L = Math.floor(z / S.h - .01), col = i => pal[i].list[L % pal[i].list.length];
    const mask = Geo.inside(sg, W, H, x0, y0, s), up = Z + S.top * S.h < h ? Geo.inside(Geo.section(g, Z + S.top * S.h), W, H, x0, y0, s) : null, lo = Z - S.bottom * S.h > 0 ? Geo.inside(Geo.section(g, Z - S.bottom * S.h), W, H, x0, y0, s) : null;
    const b = S.bore && g.bore, lid = b && z > b.z - .01 && z <= b.z + S.h * (S.bore === 2 ? 3 : 1.5);
    for (const c of [ca, cb, cm]) { c.width = W; c.height = H; } const im = xm.createImageData(W, H), fl = xb.createImageData(W, H);
    for (let i = 0; i < mask.length; i++) { let m = mask[i]; if (lid && !m) { const X = (i % W + .5) / s + x0, Y = (Math.floor(i / W) + .5) / s + y0; for (const q of b.at) if (Math.hypot(X - q[0], Y - q[1]) < b.r + .3 && (S.bore === 1 || Math.abs(L % 2 ? Y - q[1] : X - q[0]) > b.s)) m = 2; } im.data[i * 4 + 3] = m ? 255 : 0; fl.data[i * 4 + 3] = 255; if (m === 2 || m && (S.top && !(up && up[i]) || S.bottom && !(lo && lo[i]))) fl.data[i * 4 + 1] = S.vase && !(lo && !lo[i] || !lo) ? 0 : 255; }
    xm.putImageData(im, 0, 0); xb.putImageData(fl, 0, 0); xa.fillStyle = css(col(0)); xa.fillRect(0, 0, W, H);
    const groups = new Map(); for (let i = 0; i < sg.length; i += 5) { const t = sg[i + 4], k = g.K[t] ? g.K[t] - 1 : pal.length < 2 || !g.two || Math.sin(g.F[t * 3]) > 0 ? 0 : 1; (groups.get(k) || groups.set(k, []).get(k)).push(i); }
    const path = (x, l) => { x.beginPath(); for (const i of l) { x.moveTo((sg[i] - x0) * s, (sg[i + 1] - y0) * s); x.lineTo((sg[i + 2] - x0) * s, (sg[i + 3] - y0) * s); } };
    xa.lineCap = xb.lineCap = 'round'; const all = [...groups.values()].flat(), wd = .45 * s;
    if (groups.size > 1 || !groups.has(0)) for (const [k, l] of groups) { path(xa, l); xa.lineWidth = 7 * s; xa.strokeStyle = css(col(Math.min(k, pal.length - 1))); xa.stroke(); }
    path(xb, all); if (S.pattern === 10) for (let k = 26; k > 0; k--) { const e = Math.max(.9, .45 / Math.max(.03, S.fill)); for (const [x, v] of [[.3, 255], [-.3, 0]]) { xb.globalCompositeOperation = 'lighten'; xb.lineWidth = 2 * s * (S.walls * .45 + k * e + x); xb.strokeStyle = v ? '#0000ff' : '#000'; if (!v) xb.globalCompositeOperation = 'darken', xb.strokeStyle = '#00ff00'; xb.stroke(); } } xb.globalCompositeOperation = 'source-over';
    for (let k = S.walls; k > 0; k--) { xb.lineWidth = 2 * wd * k; xb.strokeStyle = `rgb(255,${k === 1 ? 255 : 0},0)`; xb.stroke(); xb.lineWidth = 2 * wd * k - wd * .35; xb.strokeStyle = `rgb(255,${k === 1 ? 255 : 0},255)`; xb.stroke(); }
    xa.globalCompositeOperation = 'destination-in'; xa.drawImage(cm, 0, 0); xa.globalCompositeOperation = 'source-over';
    const tex = im => { const t = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, t); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, im); for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v); return t; };
    c = { a: tex(ca), b: tex(cb), x0, y0, w: W / s, h: H / s }; caps.set(key, c); if (caps.size > 14) { const [k, o] = caps.entries().next().value; gl.deleteTexture(o.a); gl.deleteTexture(o.b); caps.delete(k); } return c;
  }

  const S = { items: [], h: .2, walls: 2, top: 5, bottom: 3, fill: .15, pattern: 0, line: [.6, .55, .7] };
  let yaw = -.5, pitch = .5, zoom = 1, aim = { c: [0, 0, 10], r: 30 }, sl = [0, 0];
  const frame = () => { let x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9, h = 0; const add = (x, y, w, d, z) => { x0 = Math.min(x0, x - w / 2); x1 = Math.max(x1, x + w / 2); y0 = Math.min(y0, y - d / 2); y1 = Math.max(y1, y + d / 2); h = Math.max(h, z); }; for (const i of S.items) for (const p of i.at) add(p[0], p[1], i.g.size[0], i.g.size[1], i.g.size[2]); if (S.tower) add(S.tower.x, S.tower.y, 24, 16, 0); if (x1 < x0) return; aim = { c: [(x0 + x1) / 2, (y0 + y1) / 2, h * .42], r: Math.max(Math.hypot(x1 - x0, y1 - y0) / 2 * 1.02, h * .74) + 2, h, y1 }; };
  const eye = (s, w, h) => {
    const r = s.live ? Math.max(aim.r + 10, (aim.h + 44) * .74) : aim.r, D = r * 2.95 / Math.min(1, w / h * .95) / zoom, cp = Math.cos(pitch), sp = Math.sin(pitch), cy = Math.cos(yaw), sy = Math.sin(yaw), fw = [-cp * sy, cp * cy, -sp], rt = [cy, sy, 0], up = [rt[1] * fw[2], -rt[0] * fw[2], rt[0] * fw[1] - rt[1] * fw[0]];
    const c = aim.c.map((v, i) => v + rt[i] * sl[0] + up[i] * sl[1]); if (s.live) c[2] = (aim.h + 40) * .5 + 7; return { e: c.map((v, i) => v - fw[i] * D), fw, rt, up, D, t: Math.tan(.36), ar: w / h };
  };
  function camera(s, w, h) {
    const { e, fw, rt, up, t, ar } = eye(s, w, h), f = 1 / t, n = 5, F = 1800, d = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2], V = [rt[0], up[0], -fw[0], 0, rt[1], up[1], -fw[1], 0, rt[2], up[2], -fw[2], 0, -d(rt, e), -d(up, e), d(fw, e), 1];
    const P = [f / ar, 0, 0, 0, 0, f, 0, 0, 0, 0, (F + n) / (n - F), -1, 0, 0, 2 * F * n / (n - F), 0], M = new Float32Array(16); for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) for (let k = 0; k < 4; k++) M[c * 4 + r] += P[k * 4 + r] * V[c * 4 + k]; return M;
  }
  // A palette entry is a list of colors that take turns, and how they look together.
  const paint = l => { const a = new Float32Array(216), b = new Float32Array(36), n = new Int32Array(12).fill(1); l.slice(0, 12).forEach((p, i) => { for (let k = 0; k < 6; k++) a.set(p.list[k % p.list.length], (i * 6 + k) * 3); b.set(p.avg, i * 3); n[i] = Math.min(6, p.list.length); }); gl.uniform3fv(U.pal, a); gl.uniform3fv(U.avg, b); gl.uniform1iv(U.many, n); };
  const plain = c => ({ list: [c], avg: c }), put = (o, c = [1, 1, 1]) => { gl.uniform3fv(U.off, o); gl.uniform3fv(U.scl, c); }, mode = m => gl.uniform1i(U.mode, m);
  function render(s, w, h) {
    gl.viewport(0, 0, w, h); gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT); gl.enable(gl.DEPTH_TEST); gl.enable(gl.BLEND); gl.blendFuncSeparate(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA, gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.uniformMatrix4fv(U.cam, false, camera(s, w, h)); gl.uniform3fv(U.line, s.line); gl.uniform1f(U.lay, s.h); gl.uniform1f(U.fill, s.fill); gl.uniform1i(U.pattern, s.pattern); gl.uniform1f(U.fuzzy, s.fuzzy ? 1 : 0); gl.uniform1f(U.ghost, 0); gl.uniform1i(U.marks, s.marks ? 1 : 0); gl.uniform1i(U.kinds, s.kinds ? 1 : 0); gl.uniform1i(U.vase, s.vase ? 1 : 0); gl.uniform1i(U.axis, s.slash ? s.slash.axis : -1); gl.uniform1f(U.at, s.slash ? s.slash.at : 0);
    if (!s.bare) { mode(3); put([0, 0, 0]); gl.uniform4f(U.area, aim.c[0], aim.c[1], 1, 1); gl.depthMask(false); show(BED); gl.depthMask(true); }
    const cuts = s.cuts; gl.uniform1i(U.ridges, cuts ? 1 : 0); let c = 0; const glass = [], tops = [];
    for (const it of s.items) for (let i = 0; i < it.at.length; i++, c++) {
      const g = it.g, H = g.size[2], z = cuts ? Math.min(H, cuts[c]) : 1e9, off = [it.at[i][0], it.at[i][1], 0]; g.two = it.two; if (cuts && !(s.skip && c in s.skip)) glass.push([it, off, z]);
      if (z <= 0) continue; paint(it.pal); gl.uniform1i(U.two, it.two ? 1 : 0); gl.uniform1f(U.cut, z); gl.uniform3f(U.tint, it.bad?.[i] ? .62 : 0, 0, 0); mode(0); put(off); show(ready(g)); gl.uniform3f(U.tint, 0, 0, 0);
      if (cuts) { const k = cap(g, z, s, it.pal); gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, k.a); gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, k.b); mode(1); gl.uniform2f(U.off2, off[0] + k.x0, off[1] + k.y0); gl.uniform4f(U.area, 0, 0, k.w, k.h); put([off[0] + k.x0, off[1] + k.y0, z], [k.w, k.h, 1]); show(CAP);
        if (s.brim) { gl.uniform1i(U.ridges, 0); mode(2); paint([plain(it.pal[0].avg.map(v => v * .8 + .08))]); const b = brim(g, s.brim); put(off); show(loose(b)); gl.uniform1i(U.ridges, 1); }
        if (it.props) { mode(4); paint(s.props); put(off); gl.uniform1f(U.cut, z); show(loose(it.props)); } }
    }
    const top = cuts ? Math.max(0, ...glass.map(x => x[2])) : 0;
    if (s.tower) { mode(4); if (cuts) { if (top > 0) { paint(s.tower.pal); gl.uniform1f(U.cut, top); put([s.tower.x, s.tower.y, 0]); show(loose(s.tower.v)); paint([plain(s.tower.pal[0].avg)]); } } else { gl.uniform1f(U.cut, 1e9); paint([plain(s.tower.bad ? [.9, .25, .2] : [.66, .56, .86])]); gl.uniform1f(U.ghost, .55); put([s.tower.x, s.tower.y, .2], [24, 16, .4]); show(BOX); gl.uniform1f(U.ghost, 0); } }
    if (s.slash) { mode(2); paint([plain([.36, .24, .72])]); const a = s.slash.axis, g = s.items[0], lo = [g.at[0][0] - g.g.size[0] / 2, g.at[0][1] - g.g.size[1] / 2, 0], sz = g.g.size, u = (a + 1) % 3, v = (a + 2) % 3; for (const [x, y] of [[u, v], [v, u]]) for (const e of [-3, sz[y] + 3]) { const p = [0, 0, 0], d = [.5, .5, .5]; p[a] = lo[a] + (a < 2 ? s.slash.at + sz[a] / 2 : s.slash.at); p[x] = lo[x] + sz[x] / 2; d[x] = sz[x] + 6; p[y] = lo[y] + e; put(p, d); show(BOX); } }
    if (s.live) {
      gl.uniform1i(U.ridges, 0); mode(2); const white = [.93, .92, .97];
      const head = (x, y, z, c, on) => { const b = (c, o, d, m) => { paint([plain(c)]); put(o, d); show(m); }; b(on ? white : white.map(v => v * .8), [x, y, z + 13], [11, 11, 15], BOX); b([.35, .33, .42], [x, y, z + 21.5], [8, 8, 2.5], BOX); b([.88, .68, .29], [x, y, z], [3, 3, 5.6], TIP); b(c || [.3, .28, .35], [x, y - 5.7, z + 13], [3.6, 1, 3.6], DISC); };
      const X = aim.c[0], Y = aim.y1 + 14; s.heads.forEach((c, i) => i === s.active && s.spot ? head(s.spot[0], s.spot[1], s.spot[2], c, 1) : head(X + (i - 1.5) * 19, Y, aim.h + 22, c, 0)); paint([plain([.34, .31, .42])]); put([X, Y + 7, aim.h + 38], [92, 3, 5]); show(BOX);
    }
    if (cuts && s.live) { gl.uniform1f(U.ghost, .17); mode(0); gl.depthMask(false); for (const [it, off, z] of glass) { const l = v => v.map(x => x * .5 + .45); paint(it.pal.map(p => ({ list: p.list.map(l), avg: l(p.avg) }))); gl.uniform1i(U.two, it.two ? 1 : 0); gl.uniform1f(U.cut, z); put(off); show(ready(it.g)); } gl.depthMask(true); gl.uniform1f(U.ghost, 0); }
  }
  // The thin edge around the first layer, as a flat ring of short pieces.
  const brims = new Map();
  function brim(g, w) { const k = g.id + ';' + w; if (brims.has(k)) return brims.get(k); const sg = Geo.section(g, .25), v = []; for (let i = 0; i < sg.length; i += 5) { const dx = sg[i + 2] - sg[i], dy = sg[i + 3] - sg[i + 1], l = Math.hypot(dx, dy); if (l < .01) continue; let nx = dy / l, ny = -dx / l; const mx = (sg[i] + sg[i + 2]) / 2, my = (sg[i + 1] + sg[i + 3]) / 2; if (Geo.isIn(sg, mx + nx * .2, my + ny * .2)) { nx = -nx; ny = -ny; } if (Geo.isIn(sg, mx + nx * w, my + ny * w)) continue; const q = (x, y) => [x, y, .12, 0, 0, 1, 1.57, 0, 0], A = q(sg[i], sg[i + 1]), B = q(sg[i + 2], sg[i + 3]), C = q(sg[i + 2] + nx * w, sg[i + 3] + ny * w), D = q(sg[i] + nx * w, sg[i + 1] + ny * w), t0 = Math.atan2(ny, nx); for (const P of [[sg[i], sg[i + 1]]]) for (let k = -3; k < 3; k++) v.push(...q(...P), ...[k, k + 1].flatMap(e => q(P[0] + w * Math.cos(t0 + e * .12), P[1] + w * Math.sin(t0 + e * .12)))); v.push(...A, ...B, ...C, ...A, ...C, ...D); } const f = new Float32Array(v); brims.set(k, f); return f; }

  let due = 0;
  function draw() { if (due) return; due = requestAnimationFrame(() => { due = 0; const r = canvas.getBoundingClientRect(); if (!r.width) return; const q = Math.min(2, devicePixelRatio || 1), w = Math.round(r.width * q), h = Math.round(r.height * q); if (canvas.width !== w || canvas.height !== h) { canvas.width = w; canvas.height = h; } render(S, w, h); }); }
  new ResizeObserver(draw).observe(canvas);
  // A finger turns the view sideways, and up and down scrolls the page, unless a tool has the finger. Two fingers zoom and slide.
  let last = null, tool = null, held = false; const down = new Map();
  const ray = e => { const r = canvas.getBoundingClientRect(), { e: o, fw, rt, up, t, ar } = eye(S, r.width, r.height), x = ((e.clientX - r.left) / r.width * 2 - 1) * t * ar, y = (1 - (e.clientY - r.top) / r.height * 2) * t, d = fw.map((v, i) => v + rt[i] * x + up[i] * y), l = Math.hypot(...d); return { o, d: d.map(v => v / l) }; };
  canvas.addEventListener('pointerdown', e => { down.set(e.pointerId, [e.clientX, e.clientY]); canvas.setPointerCapture(e.pointerId); if (down.size > 1) { if (held) tool.end?.(); held = false; last = null; return; } last = [e.clientX, e.clientY, 0]; held = !!tool?.start?.(ray(e), e); });
  canvas.addEventListener('pointermove', e => {
    if (!down.has(e.pointerId)) return; const was = [...down.values()].map(p => [...p]); down.set(e.pointerId, [e.clientX, e.clientY]);
    if (down.size === 2) { const now = [...down.values()], far = p => Math.hypot(p[0][0] - p[1][0], p[0][1] - p[1][1]) || 1, k = aim.r * .9 / canvas.clientHeight / zoom; zoom = Math.max(.5, Math.min(5, zoom * far(now) / far(was))); sl[0] -= (now[0][0] + now[1][0] - was[0][0] - was[1][0]) * k; sl[1] += (now[0][1] + now[1][1] - was[0][1] - was[1][1]) * k; draw(); return; }
    if (!last) return; const dx = e.clientX - last[0], dy = e.clientY - last[1], go = last[2] + Math.hypot(dx, dy); last = [e.clientX, e.clientY, go]; if (held) { tool.move?.(ray(e), e); return; }
    yaw -= dx * .011; if (e.pointerType === 'mouse' || tool) pitch = Math.max(.05, Math.min(1.5, pitch + dy * .008)); draw();
  });
  const up = e => { const tap = last && last[2] < 6 && down.size === 1 && e.type === 'pointerup'; down.delete(e.pointerId); if (held) tool.end?.(); else if (tap) tool?.tap?.(ray(e), e); held = false; last = null; };
  canvas.addEventListener('pointerup', up); canvas.addEventListener('pointercancel', up);
  canvas.addEventListener('dblclick', () => { if (!tool) { zoom = zoom > 1 ? 1 : 1.7; draw(); } });
  return {
    ok: true, canvas, draw, frame, S,
    mount(el) { if (canvas.parentNode !== el) el.prepend(canvas); draw(); },
    set(o) { Object.assign(S, o); draw(); },
    fit() { yaw = -.5; pitch = .5; zoom = 1; sl = [0, 0]; frame(); draw(); }, zoom(k) { zoom = Math.max(.5, Math.min(5, zoom * k)); draw(); }, aim(y, p) { yaw = y; pitch = p; draw(); },
    hands(t) { tool = t; canvas.style.touchAction = t ? 'none' : 'pan-y'; canvas.style.cursor = t?.cursor || 'grab'; },
    thumb(items) { const was = [S.items, S.tower, aim, yaw, pitch, zoom, sl]; S.items = items; S.tower = null; frame(); yaw = -.5; pitch = .45; zoom = 1.14; sl = [0, 0]; canvas.width = canvas.height = 220; render({ items, h: .2, walls: 2, top: 5, bottom: 3, fill: .15, pattern: 0, line: [0, 0, 0], bare: 1 }, 220, 220); const u = canvas.toDataURL('image/png'); [S.items, S.tower, aim, yaw, pitch, zoom, sl] = was; draw(); return u; },
  };
})();
