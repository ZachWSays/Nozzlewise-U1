// The demo phone: the app's main pages rebuilt for the browser, with a pretend printer behind them.
const $ = (q, r = document) => r.querySelector(q), phone = $('#phone');
const rgb = h => [1, 3, 5].map(i => parseInt(h.slice(i, i + 2), 16) / 255);
const esc = s => String(s).replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const I = Object.fromEntries(Object.entries({
  back: 'M20 12H5M11 6l-6 6 6 6', printer: 'M7 9V4h10v5M7 17H4v-6a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v6h-3M7 14h10v6H7z', find: 'M10.5 17a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM15.5 15.5 21 21M4 10.5h13M10.5 4c3 3.5 3 9.500 0 13M10.500 4c-3 3.500-3 9.500 0 13',
  layers: 'M12 4l9 5-9 5-9-5zM3.500 13.500 12 18.500l8.500-5', move: 'M12 3v18M3 12h18M9 6l3-3 3 3M9 18l3 3 3-3M6 9l-3 3 3 3M18 9l3 3-3 3', file: 'M3 6h6l2 2h10v11H3z', console: 'M3 5h18v14H3zM7 10l3 2.500L7 15M12.500 15H17',
  down: 'M6 9l6 6 6-6', stop: 'M8 3h8l5 5v8l-5 5H8l-5-5V8zM12 8v5M12 16v.1', fit: 'M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5M12 14a2 2 0 1 0 0-4 2 2 0 0 0 0 4z', home: 'M4 11l8-7 8 7v9h-6v-6h-4v6H4z', grid: 'M4 4h7v7H4zM14 4h6v4h-6zM14 11h6v9h-6zM4 14h7v6H4z', undo: 'M9 5 4 10l5 5M4 10h10a5 5 0 0 1 0 10h-3', brush: 'M20 4 10 13l2 2 9-10zM9 14c-3 0-3 3-5 5 4 1 7 0 7-3z', bucket: 'M4 12l8-8 7 7-8 8zM4 12h15M20 15c1.500 2 1.500 4 0 4s-1.500-2 0-4z', erase: 'M9 19 4 14 14 4l6 6-9 9zM9 9l6 6M9 19h11', flat: 'M12 3v11M8 10l4 4 4-4M4 20h16', mirror: 'M12 3v18M9 7l-6 10h6zM15 7l6 10h-6z', cut: 'M6 9a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5zM6 20a2.500 2.500 0 1 0 0-5 2.500 2.500 0 0 0 0 5zM8 8l12 9M8 16l12-9', bin: 'M5 7h14M10 4h4M7 7l1 13h8l1-13', bulb: 'M9 18h6M10 21h4M12 3a6 6 0 0 0-3.500 10.900V16h7v-2.100A6 6 0 0 0 12 3z',
}).map(([k, d]) => [k, `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${d}"/></svg>`]));

const KINDS = { 'PLA': 220, 'PLA Silk': 225, 'PLA Matte': 215, 'PETG': 250, 'PCTG': 260, 'ABS': 260, 'ASA': 260, 'TPU': 230 };
const family = k => k.split(' ')[0];
const SWATCH = ['#7a4fd6', '#f0b02e', '#ff5cab', '#e23b2e', '#ff8a2a', '#2fae5b', '#17a5b0', '#2f6fe0', '#f4f1ea', '#23212a'];
const BRANDS = ['Generic', 'Snapmaker', 'Polymaker', 'Elegoo', 'Overture', 'SUNLU', 'eSUN', 'Bambu Lab', 'Prusament', 'Creality'];
const fresh = () => ({ layer: PROCESS[D.proc], walls: 2, top: 5, bottom: 3, fill: 15, pattern: 0, brim: 'Automatic', brimw: 5, seam: 'Lined up', speed: 100, nozzle: 0, bed: 65, iron: 'Off', fuzzy: 'Off', vase: false, holes: 0, foot: .15 });
const bare = () => ({ on: 'None', bed: false, angle: 0, only: false, base: null, face: null, gentle: true, bore: 0 });
const D = {
  page: 'printers', tab: 'print', items: [], sel: 0, proc: '0.20 Standard', set: null, sup: bare(), tow: { on: true, kind: 'Rectangle', wall: null, x: null, y: null }, byPart: false, mode: 'Look', layers: true, kinds: false, sub: null, undo: [], hand: false, open: {}, sliced: null, busy: 0, layer: 1, looked: false,
  spools: [{ k: 'PLA Silk', c: '#7a4fd6' }, { k: 'PLA', c: '#f0b02e' }, { k: 'PETG', c: '#23212a' }, { k: 'PLA', c: '#ff5cab' }], light: true, bright: 80, solid: false, seen3d: false, fans: [0, 0], xyz: [135, 135, 20], step: 10, rate: 100,
  job: null, done: 0, files: [], sheet: null, ticks: [true, true, false], log: 'Pretend printer. Try M105 or help.\n', temps: [32, 32, 31, 31], bedt: 33,
};
const white = '#cfcad6';
const time = m => { m = Math.max(1, Math.round(m)); return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${m % 60} min`; };
const mainPic = id => View.ok ? `<img src="${picOf(id)}" alt="${Geo.BASE[id].name}">` : '', jobPic = (j, x = '') => j.pic ? `<img src="${j.pic}" alt="${j.name}" ${x ? `style="${x}"` : ''}>` : '';
const btn = (a, label, c = '', x = '') => `<button type="button" class="p ${c}" data-a="${a}" ${x}>${label}</button>`;
const bar = (t, sub, right = '', back) => `<div class="bar">${back ? `<button type="button" class="back" data-a="${back}" aria-label="Back">${I.back}</button>` : ''}<h3>${t}${sub ? `<small class="${sub === 'Printing' ? 'go2' : ''}">${sub}</small>` : ''}</h3>${right}</div>`;
const tabs = (list, cur, a) => `<div class="tabs">${list.map(([k, i, l]) => `<button type="button" data-a="${a}:${k}" class="${k === cur ? 'on' : ''}">${I[i]}${l}</button>`).join('')}</div>`;
const main = () => tabs([['printers', 'printer', 'Printers'], ['drop', 'find', '3Drop'], ['slice', 'layers', 'Slice']], D.page, 'go');
const sw = (a, on, l) => `<button type="button" class="sw2" role="switch" aria-checked="${on}" aria-label="${l}" data-a="${a}"></button>`;
const pick = (id, l, opts, v, c = '') => `<label class="row"><span class="${c}">${l}</span><select data-s="${id}" id="s-${id.replace('.', '_')}">${opts.map(([k, t]) => `<option value="${k}" ${String(k) === String(v) ? 'selected' : ''}>${t}</option>`).join('')}</select></label>`;
const pm = (id, l, v, ch) => `<div class="row"><span>${l}</span><b class="${ch ? 'ch' : ''}">${v}</b><span class="pm"><button type="button" data-a="less:${id}" aria-label="${l} less">−</button><button type="button" data-a="more:${id}" aria-label="${l} more">+</button></span></div>`;
const range = (id, v, max, min = 0, l = '') => `<input type="range" id="r-${id}" data-r="${id}" min="${min}" max="${max}" value="${v}" aria-label="${l}" style="--v:${(v - min) / (max - min) * 100}%">`;
const fold = (id, t, sub, inside) => `<div class="box"><button type="button" class="fold" data-a="fold:${id}" aria-expanded="${!!D.open[id]}"><span><b>${t}</b><small class="dim">${sub}</small></span>${I.down}</button>${D.open[id] ? inside : ''}</div>`;
const state = () => D.job ? (D.job.paused ? 'Paused' : 'Printing') : 'Ready';

function printers() {
  const j = D.job;
  return bar('Printers', '', '') + `<div class="body"><div class="pic ${D.light ? '' : 'off'}" data-a="printer" role="button" tabindex="0" aria-label="Open Snapmaker U1"><img src="img/camera.jpg" alt="Camera picture from inside a U1"></div>
  <div class="box row"><button type="button" data-a="printer" style="text-align:left"><b style="font-size:17px">Snapmaker U1</b><small id="st">${state()}</small>${j ? `<small>${j.name}, <span id="pc"></span></small>` : `<small>Nozzle 1 ${Math.round(D.temps[0])}°, bed ${Math.round(D.bedt)}°</small>`}</button>${j ? jobPic(j, 'width:64px;height:56px;object-fit:contain') : ''}<span style="display:grid;justify-items:center;gap:2px;flex:none">${I.bulb}${sw('light', D.light, 'Light')}</span></div>
  <div class="note">Tap the printer to open it. To print something, find a model in the 3Drop tab.</div></div>` + main();
}
function drop() {
  return bar('3Drop', D.adding ? 'Adding to the plate' : '') + `<div class="body"><div class="fake"><b>The real app doesn't look like this</b><p>There, this tab is a web browser. It opens 3Drop, which searches several model sites at once, and you download from sites like Printables, Thingiverse and MakerWorld.</p><p>A web page can't show that, so here are six samples to play with.</p></div><h4 class="h">Samples, only in this demo</h4><div class="models">${Object.entries(Geo.BASE).map(([id, m]) => `<button type="button" data-a="get:${id}">${mainPic(id)}<b>${m.name}</b><small class="dim">${m.note}</small></button>`).join('')}</div></div>` + main();
}
const headBox = lit => `<div class="heads" id="heads">${D.spools.map((x, i) => { const on = lit ? lit.includes(i) : D.job && (D.job.route[D.job.active] ?? D.job.active) === i, l = x && rgb(x.c).reduce((a, b) => a + b) > 1.7; return `<button type="button" data-a="tool:${i}" class="${on ? 'on' : ''}" data-h="${i}"><i style="background:${x ? x.c : 'none'};color:${x ? (l ? '#1d1b20' : '#fff') : 'inherit'}">${i + 1}</i>${x ? x.k : 'Empty'}<b id="t${i}">${Math.round(D.temps[i])}°</b></button>`; }).join('')}</div>`;
function printer() {
  const j = D.job, t = D.tab; let b;
  if (t === 'print') b = `<div class="pic ${j && D.solid ? 'solid' : ''} ${D.light ? '' : 'off'}" id="pic">${j ? `<div class="seg"><button type="button" class="${D.solid ? '' : 'on'}" data-a="cam">Camera</button><button type="button" class="${D.solid ? 'on' : ''}" data-a="solid">3D print</button></div>` : ''}${j && D.solid ? '' : '<img src="img/camera.jpg" alt="Camera picture from inside a U1"><span class="fps">Example picture</span>'}</div>
    ${j ? `<div class="box"><div class="big">${jobPic(j)}<span><strong id="pc"></strong><br>${j.name}</span></div><div class="prog"><i id="pbar"></i></div><div class="trio"><span>Left<b id="left"></b></span><span>Done at<b id="at"></b></span><span>Layer<b id="ln"></b></span></div></div><div class="pair">${btn('pause', j.paused ? 'Resume' : 'Pause')}${btn('cancel', 'Cancel', 'w')}</div>${j.names.length > 1 ? btn('skip', 'Skip objects', 's') : ''}` : btn('go:' + (D.items.length ? 'slice' : 'drop'), D.done ? 'Print something else' : 'Choose something to print')}${headBox()}<div class="pair"><div class="box"><small class="dim">Bed</small><b style="font-size:19px;font-weight:500" id="bedt">${Math.round(D.bedt)}°</b></div><div class="box"><small class="dim">Chamber</small><b style="font-size:19px;font-weight:500">29°</b></div></div>`;
  if (t === 'control') b = headBox() + `<div class="box"><div class="row"><b>Light</b>${sw('light', D.light, 'Light')}</div>${range('bright', D.bright, 100, 0, 'Brightness')}</div>
    ${j ? `<div class="box"><div class="row"><b>Speed</b><span id="v-rate">${D.rate}%</span></div>${range('rate', D.rate, 200, 50, 'Speed')}</div>` : `<div class="box"><h4>Move</h4><small class="dim" id="xyz">X ${D.xyz[0]}  Y ${D.xyz[1]}  Z ${D.xyz[2]}</small><div class="modes" style="margin:8px 0">${[0.1, 1, 10, 50].map(x => `<button type="button" class="${x === D.step ? 'on' : ''}" data-a="step:${x}">${x} mm</button>`).join('')}</div><div class="pad"><span></span><button type="button" data-a="jog:1,1">Y+</button><span></span><button type="button" data-a="jog:2,1">Z+</button><button type="button" data-a="jog:0,-1">X−</button><button type="button" class="home" data-a="home" aria-label="Home">${I.home}</button><button type="button" data-a="jog:0,1">X+</button><span></span><span></span><button type="button" data-a="jog:1,-1">Y−</button><span></span><button type="button" data-a="jog:2,-1">Z−</button></div></div>`}
    <div class="box"><h4>Top cover</h4>${['Exhaust fan', 'Circulation fan'].map((x, i) => `<div class="row"><span>${x}</span><span id="v-fan${i}">${D.fans[i] || 'Off'}${D.fans[i] ? '%' : ''}</span></div>${range('fan' + i, D.fans[i], 100, 0, x)}`).join('')}</div>`;
  if (t === 'files') b = D.files.length ? D.files.map((f, i) => `<div class="box row">${jobPic(f, 'width:54px;height:50px;object-fit:contain;flex:none')}<span style="flex:1"><b>${f.name}</b><small>${time(f.min)}, ${f.g.toFixed(1)} g</small></span>${btn('again:' + i, 'Print', 's', (j ? 'disabled ' : '') + 'style="width:84px"')}</div>`).join('') : '<div class="box"><h4>Nothing here yet</h4><span class="dim">Files you send to the printer show up here.</span></div>';
  if (t === 'console') b = `<div class="box con" id="con">${esc(D.log)}</div><form class="say2" id="say2"><input id="cmd" placeholder="G-code" autocomplete="off" autocapitalize="characters" aria-label="G-code">${'<button class="p">Send</button>'}</form>`;
  return bar('Snapmaker U1', state(), `<button type="button" data-a="estop" aria-label="Emergency stop" style="color:#d5372b">${I.stop}</button>`, 'go:printers') + `<div class="body">${b}</div>` + tabs([['print', 'layers', 'Print'], ['control', 'move', 'Control'], ['files', 'file', 'Files'], ['console', 'console', 'Console']], t, 'tab');
}
function sheet() {
  const s = D.sheet; if (!s) return ''; let b = '', mid = 'mid';
  if (s.is === 'start') {
    const f = s.f, to = n => f.route[n] ?? n, bad = f.used.map(n => { const x = D.spools[to(n)]; return !x ? `Nozzle ${to(n) + 1} is empty.` : family(x.k) !== f.kinds[n] ? `Sliced for ${f.kinds[n]}, but nozzle ${to(n) + 1} has ${x.k}. It may not stick, or could clog. Slicing again is better.` : ''; }).filter(Boolean), stop = f.used.some(n => !D.spools[to(n)]);
    b = `<div class="big">${jobPic(f, 'width:60px;height:54px')}<span><h3>${f.name}</h3><small class="dim">${time(f.min)}, ${f.g.toFixed(1)} g</small></span></div><div class="box"><h4>Which nozzle prints what</h4>${f.used.map(n => `<label class="row"><i class="dot" style="background:${D.spools[to(n)]?.c || white}"></i><span style="flex:1">${f.kinds[n]}</span><select data-s="fmap${n}" id="s-fmap${n}">${D.spools.map((x, k) => `<option value="${k}" ${k === to(n) ? 'selected' : ''} ${x ? '' : 'disabled'}>Nozzle ${k + 1}, ${x ? x.k : 'empty'}</option>`).join('')}</select></label>`).join('')}</div>${bad.map(x => `<div class="note bad">${x}</div>`).join('')}<div>${[['Bed leveling', 'Measures the bed first'], ['Flow calibration', 'Tunes the nozzles for the filament'], ['Timelapse', 'Films with the printer\'s camera']].map(([x, y], i) => `<button type="button" class="chk" role="checkbox" aria-checked="${D.ticks[i]}" data-a="tick:${i}"><i></i><span>${x}<small class="dim">${y}</small></span></button>`).join('')}</div><div class="pair">${btn('shut', 'Back', 's')}${btn('start', bad.length ? 'Print anyway' : 'Start print', bad.length ? 'w' : '', stop ? 'disabled' : '')}</div>`;
  }
  if (s.is === 'tool') {
    const x = D.spools[s.n], lock = !!D.job; mid = '';
    b = `<h3>Nozzle ${s.n + 1}</h3>${x ? `<label class="row"><span>Brand</span><select data-s="brand" id="s-brand" ${lock ? 'disabled' : ''}>${BRANDS.map(k => `<option ${k === (x.b || 'Generic') ? 'selected' : ''}>${k}</option>`).join('')}</select></label><label class="row"><span>Filament</span><select data-s="kind" id="s-kind" ${lock ? 'disabled' : ''}>${Object.keys(KINDS).map(k => `<option ${k === x.k ? 'selected' : ''}>${k}</option>`).join('')}</select></label><div class="cols">${SWATCH.map(c => `<button type="button" data-a="color:${c}" class="${c === x.c ? 'on' : ''}" style="background:${c}" aria-label="Color ${c}" ${lock ? 'disabled' : ''}></button>`).join('')}</div>` : '<p class="dim" style="margin:0">Nothing is loaded here.</p>'}<div class="pair">${btn('load', 'Load', 's', x || lock ? 'disabled' : '')}${btn('unload', 'Unload', 's', !x || lock ? 'disabled' : '')}</div>${lock ? '<small class="dim">Not during a print.</small>' : ''}${btn('shut', 'Done')}`;
  }
  if (s.is === 'skip') b = `<h3>Skip objects</h3><small class="dim">Tap the one that has gone wrong. The rest keeps printing.</small><div class="map">${D.job.names.map((n, i) => `<button type="button" data-a="drop1:${i}" class="${i in D.job.skip ? 'gone' : ''}" ${i in D.job.skip ? 'disabled' : ''}>${i in D.job.skip ? 'Skipped' : `${i + 1}<small>${n}</small>`}</button>`).join('')}</div>${btn('shut', 'Done')}`;
  if (s.is === 'cancel') b = `<h3>Cancel this print?</h3><span class="dim">It can't be continued afterwards.</span><div class="pair">${btn('shut', 'Keep printing', 's')}${btn('really', 'Cancel print', 'w')}</div>`;
  if (WINDOWS[s.is]) { mid = s.is === 'mix' ? '' : mid; b = WINDOWS[s.is](s); }
  if (s.is === 'msg') b = `<h3>${s.t}</h3><span class="dim">${s.b}</span>${btn('shut', 'OK')}`;
  return `<div class="veil ${mid}" data-a="veil"><div class="sheet" role="dialog" aria-modal="true">${b}</div></div>`;
}

let where = '';
function paint() {
  const old = $('.body', phone), at = D.page + D.tab + D.sub, top = old && where === at ? old.scrollTop : 0, sh = $('.sheet', phone)?.scrollTop || 0, f = document.activeElement, fid = phone.contains(f) && (f.id ? '#' + f.id : f.dataset.a && `[data-a="${CSS.escape(f.dataset.a)}"]`);
  where = at;
  phone.innerHTML = { printers, drop, slice, printer }[D.page]() + sheet();
  $('.body', phone).scrollTop = top; if (D.sheet) $('.sheet', phone).scrollTop = sh;
  if (fid) $(fid, phone)?.focus({ preventScroll: true });
  look(); live(); coach();
}
function look() {
  const el = $('#view', phone), pic = $('#pic', phone), j = D.job, dark = phone.dataset.dark === '1';
  if (D.page === 'slice' && el) { drawPlate(); View.mount(el); label(); }
  else if (D.page === 'printer' && D.tab === 'print' && j && D.solid && pic) {
    View.hands(null); const r = j.route, pal = l => l.map(s => entry(s, r)), faint = p => ({ list: p.list.map(c => c.map(v => v * .6 + .34)), avg: p.avg.map(v => v * .6 + .34) });
    View.set({ ...print(j.set), items: j.items.map(i => ({ ...i, pal: pal(i.slots) })), props: [entry(j.sup.base ?? j.used[0], r), entry(j.sup.face ?? j.sup.base ?? j.used[0], r)].map((p, k) => j.sup[k ? 'face' : 'base'] === null ? faint(p) : p), bore: j.sup.bore, tower: j.tower && { ...j.tower, pal: pal(j.used) }, live: 1, kinds: 0, marks: 0, slash: null, skip: j.skip, line: [.45, .36, .7], heads: D.spools.map(x => x && rgb(x.c)) }); grow(j, performance.now());
    View.mount(pic); if (D.framed !== j) { D.framed = j; View.fit(); }
  }
}
// How far the pretend print is, and where its toolhead is right now.
function grow(j, now) {
  const L = Math.max(1, Math.ceil(j.t * j.L)), c = cutsAt(j.items, L, j.set.layer, j.turn).map((z, i) => Math.min(z, j.skip[i] ?? 1e9)), all = j.items.flatMap(i => i.at.map(p => [i, p])), on = all.map((_, i) => i).filter(i => !(i in j.skip) && c[i] > 0 && (j.turn ? c[i] < all[i][0].g.size[2] - .01 : c[i] >= L * j.set.layer - .01)), k = on.length ? on[Math.floor(now / 1100) % on.length] : 0, [i, p] = all[k], z = Math.max(.1, c[k] - .05);
  if (i.ring?.z !== z) { const s = Geo.section(i.g, Math.min(z, i.g.size[2] - .05)), l = []; for (let n = 0; n < s.length; n += 5) l.push([s[n], s[n + 1]]); i.ring = { z, l: l.sort((a, b) => Math.atan2(a[1], a[0]) - Math.atan2(b[1], b[0])) }; }
  const q = i.ring.l[Math.floor(now / 1100 % 1 * i.ring.l.length)] || [0, 0]; View.set({ cuts: c, active: j.route[j.active] ?? j.active, spot: [p[0] + q[0], p[1] + q[1], c[k]] });
}
const label = () => { const e = $('#ltext', phone); if (e) e.textContent = `Layer ${D.layer} of ${layersOf()}` + (inTurn() ? '' : `, ${(D.layer * D.set.layer).toFixed(2)} mm`); };
const put = (id, v) => { const e = $('#' + id, phone); if (e && e.textContent !== v) e.textContent = v; };
function live() {
  const j = D.job; D.temps.forEach((t, i) => put('t' + i, Math.round(t) + '°')); put('bedt', Math.round(D.bedt) + '°');
  if (!j) return; const N = j.L, left = j.min * (1 - j.t);
  put('pc', Math.floor(j.t * 100) + '%'); put('left', time(left)); put('at', new Date(Date.now() + left * 6e4).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })); put('ln', `${Math.max(1, Math.ceil(j.t * N))} of ${N}`);
  const b = $('#pbar', phone); if (b) b.style.width = j.t * 100 + '%';
}

const change = () => { D.sliced = null; };
const say = (t, b) => { D.sheet = { is: 'msg', t, b }; };
const A = {
  go(p) { if (p !== 'drop' || D.page !== 'slice') D.adding = false; D.page = p; D.sub = null; D.sheet = null; }, printer() { D.page = 'printer'; D.tab = 'print'; }, tab(t) { D.tab = t; },
  fit() { View.fit(); }, light() { D.light = !D.light; }, fold(k) { D.open[k] = !D.open[k]; }, cam() { D.solid = false; }, solid() { D.solid = true; D.seen3d = true; View.fit(); },
  more(k, d = 1) { const s = D.set; if (k === 'want') { C.want = Math.max(1, Math.min(8, C.spots.length + d)); return pinned(); } if (k === 'copies') { const i = it(); if (d > 0 ? copies() > 24 : i.at.length < 2) return; note(); D.sheet = null; if (d > 0) i.at.push(D.hand ? [] : [0, 0]); else i.at.pop(); settle(i); } if (k === 'speed') s.speed = Math.max(50, Math.min(150, s.speed + 10 * d)); if (k === 'nozzle') s.nozzle = Math.max(-20, Math.min(20, s.nozzle + 5 * d)); if (k === 'bed') s.bed = Math.max(0, Math.min(100, s.bed + 5 * d)); change(); },
  less(k) { A.more(k, -1); },
  slice() { if (D.busy) return; D.busy = 4; const run = setInterval(() => { D.busy += 9; const e = $('#busy', phone); if (e) e.style.width = D.busy + '%'; if (D.busy >= 100) { clearInterval(run); D.busy = 0; D.sliced = 1; D.layers = true; D.mode = 'Look'; D.layer = layersOf(); D.looked = false; $('.body', phone).scrollTop = 0; paint(); $('.body', phone).scrollTop = 0; } }, 70); },
  ask() {
    const z = sums(), u = used(), t = towerAt(), n = copies(), sup = D.sup.on !== 'None';
    D.sheet = { is: 'start', f: { name: many() ? `${D.items[0].name} and ${D.items.length - 1} more` : it().name, pic: platePic(), items: D.items.map(i => ({ g: i.g, at: i.at.map(p => [...p]), two: !single(i) && i.colors > 1, slots: single(i) ? [i.cols[0]] : [...i.cols], props: sup ? props(i) : null })), names: D.items.flatMap(i => i.at.map(() => i.name)), set: { ...D.set }, sup: { ...D.sup }, used: u, kinds: D.spools.map(x => family(x?.k || 'PLA')), route: {}, turn: inTurn() && n > 1, L: z.L, tower: hasTower() ? { x: t[0], y: t[1], v: towerShape(height(), u.length, D.tow.wall === null ? null : Math.max(0, u.indexOf(D.tow.wall)), D.tow.kind) } : null, min: z.min, g: z.g } };
  },
  again(i) { const f = D.files[i]; D.sheet = { is: 'start', f: { ...f, route: { ...f.route } } }; }, tick(i) { D.ticks[i] = !D.ticks[i]; }, shut() { D.sheet = null; }, veil() { D.sheet = null; },
  start() { const f = D.sheet.f; if (!D.files.includes(f)) D.files = [f, ...D.files.filter(x => x.name !== f.name || x.min !== f.min)]; D.job = { ...f, t: 0, skip: {}, active: f.used[0] }; D.sheet = null; D.page = 'printer'; D.tab = 'print'; D.seen3d = false; D.solid = false; D.rate = 100; },
  pause() { D.job.paused = !D.job.paused; }, cancel() { D.sheet = { is: 'cancel' }; }, really() { D.job = null; say('Print cancelled', 'The nozzles and bed are cooling down.'); },
  skip() { D.sheet = { is: 'skip' }; }, drop1(i) { const j = D.job; if (Object.keys(j.skip).length < j.names.length - 1) j.skip[i] = cutsAt(j.items, Math.ceil(j.t * j.L), j.set.layer, j.turn)[i]; else say('That\'s the last one', 'The last object can\'t be skipped, only cancelled.'); },
  tool(n) { D.sheet = { is: 'tool', n: +n }; }, color(c) { D.spools[D.sheet.n].c = c; }, load() { D.spools[D.sheet.n] = { k: 'PLA', c: '#ff5cab' }; change(); }, unload() { D.spools[D.sheet.n] = null; change(); },
  step(x) { D.step = +x; }, jog(v) { const [a, d] = v.split(',').map(Number); D.xyz[a] = +Math.max(0, Math.min(270, D.xyz[a] + d * D.step)).toFixed(1); }, home() { D.xyz = [135, 135, 10]; },
  estop() { D.job = null; say('Emergency stop', 'On a real U1 this stops everything at once. This one is pretend.'); },
};
function act(a) { const i = a.indexOf(':'); (i < 0 ? A[a] : A[a.slice(0, i)])(i < 0 ? undefined : a.slice(i + 1)); paint(); }
phone.addEventListener('click', e => { const b = e.target.closest('[data-a]'); if (!b || b.disabled) return; if (b.dataset.a === 'veil' && e.target !== b) return; act(b.dataset.a); });
phone.addEventListener('keydown', e => { if (e.key === 'Escape' && D.sheet) act('shut'); if ((e.key === 'Enter' || e.key === ' ') && e.target.getAttribute('role') === 'button') { e.preventDefault(); act(e.target.dataset.a); } });
phone.addEventListener('change', e => {
  const k = e.target.dataset.s, v = e.target.value; if (!k) return;
  const [a, b, c] = k.split('.');
  if (k.startsWith('fmap')) D.sheet.f.route[+k[4]] = +v; else if (k === 'brand') D.spools[D.sheet.n].b = v; else if (k === 'kind') { D.spools[D.sheet.n].k = v; change(); } else if (PICKS[a]) { b === undefined ? PICKS[a](v) : PICKS[a](b, v, c); if (a !== 'c') change(); } else { D.set[k] = isNaN(v) ? v : +v; if (k === 'brim' && !D.hand) settle(); change(); }
  paint();
});
phone.addEventListener('input', e => {
  const k = e.target.dataset.r, v = +e.target.value; if (!k) return; const r = e.target; r.style.setProperty('--v', (v - r.min) / (r.max - r.min) * 100 + '%');
  if (k === 'layer') { D.layer = v; View.set({ cuts: cutsAt(D.items, v, D.set.layer, inTurn()) }); label(); if (!D.looked && v < layersOf()) { D.looked = true; coach(); } }
  if (k === 'wide' || k === 'edge') { B[k] = v; put('v-b', k === 'edge' ? v + '°' : v + ' mm'); }
  if (k === 'cut') { C.at = Math.max(.5, Math.min(it().g.size[C.ax] - .5, v)); put('v-cut', `${C.at.toFixed(1)} mm from the ${SIDE[C.ax][0]}, of ${it().g.size[C.ax].toFixed(1)} mm`); drawPlate(); }
  if (k === 'ratio') { const n = [...D.sheet.share.keys()]; D.sheet.share = new Map(n.map((x, i) => [x, RATIO[v][i]])); paint(); } if (k.startsWith('part')) { D.sheet.share.set(+k[4], v); paint(); }
  if (k === 'bright') D.bright = v; if (k === 'rate') { D.rate = v; put('v-rate', v + '%'); } if (k.startsWith('fan')) { D.fans[+k[3]] = v; put('v-' + k, v ? v + '%' : 'Off'); }
});
phone.addEventListener('change', e => { if (e.target.dataset.r === 'cut') { pinned(1); paint(); } });
phone.addEventListener('submit', e => { e.preventDefault(); const c = $('#cmd').value.trim(); if (!c) return; const u = c.toUpperCase(); D.log += `> ${c}\n` + (u === 'M105' ? D.temps.map((t, i) => `T${i}:${t.toFixed(1)}`).join(' ') + ` B:${D.bedt.toFixed(1)}` : u === 'HELP' ? 'M105  temperatures\nG28   home\nM114  position' : u === 'M114' ? `X:${D.xyz[0]} Y:${D.xyz[1]} Z:${D.xyz[2]}` : 'ok') + '\n'; if (u === 'G28') D.xyz = [135, 135, 10]; paint(); $('#cmd').focus({ preventScroll: true }); });

// The pretend printer. A print takes about 45 seconds here.
let then = performance.now(), slow = 0;
function tick(now) {
  const dt = Math.min(0.1, (now - then) / 1000), j = D.job; then = now;
  D.temps = D.temps.map((t, i) => { const goal = !j || !j.used.some(n => (j.route[n] ?? n) === i) ? 31 : (j.route[j.active] ?? j.active) === i ? 220 : 150; return t + (goal - t) * Math.min(1, dt * 0.9); }); D.bedt += ((j ? j.set.bed : 31) - D.bedt) * Math.min(1, dt * 0.7);
  if (j && !j.paused) {
    j.t += dt / 45 * D.rate / 100; const n = j.used[Math.floor(j.t * 45 / 2.4) % j.used.length];
    if (n !== j.active) { j.active = n; phone.querySelectorAll('[data-h]').forEach(b => b.classList.toggle('on', +b.dataset.h === (j.route[n] ?? n))); }
    if (j.t >= 1) { D.done++; D.job = null; D.last = j; say('Print finished', `${j.name} is ready. In the app you get this as an alert, also when your phone is in your pocket.`); paint(); }
    else if (D.solid && View.canvas.isConnected && D.page === 'printer') grow(j, now);
  }
  if (now - slow > 200) { slow = now; live(); }
  requestAnimationFrame(tick);
}

// What to do next.
const STEPS = [
  ['Pick a model', 'Open the 3Drop tab and tap a sample. In the real app, you search model sites there.', () => D.page === 'drop' ? 'get:planter' : 'go:drop', () => D.items.length],
  ['Slice it', 'Change anything you want first, or just tap Slice.', () => D.page === 'slice' ? D.sub ? 'leave' : 'slice' : 'go:slice', () => D.sliced || D.job || D.done],
  ['Slide through the layers', 'See inside before you print. Drag the model to turn it.', () => D.page === 'slice' ? '#lay' : 'go:slice', () => D.looked || D.job || D.done],
  ['Send it and start', 'It checks the loaded filament first.', () => D.sheet?.is === 'start' ? 'start' : D.page === 'slice' ? 'ask' : 'go:slice', () => D.job || D.done],
  ['Watch it print', 'Tap 3D print on the camera picture. This one is done in under a minute.', () => D.page !== 'printer' ? (D.page === 'printers' ? 'printer' : 'go:printers') : D.tab !== 'print' ? 'tab:print' : D.solid ? '' : 'solid', () => D.done],
];
const stepNow = () => { const i = STEPS.findIndex(s => !s[3]()); return i < 0 ? 5 : i; };
function coach() {
  const n = stepNow(), c = $('#coach'), h = `<div class="steps" aria-hidden="true">${STEPS.map((_, i) => `<i class="${i < n ? 'on' : i === n ? 'now' : ''}"></i>`).join('')}</div>` + (n < 5 ? `<b>${STEPS[n][0]}</b><p>${STEPS[n][1]}</p>` : '<b>That\'s all there is to it</b><p>Now poke around. The buttons below jump to things people like.</p>');
  if (c.innerHTML !== h) c.innerHTML = h;
  phone.querySelectorAll('.tap').forEach(e => e.classList.remove('tap'));
  if (n < 5 && !D.sub && (!D.sheet || D.sheet.is === 'start')) { const t = STEPS[n][2](); if (t) (t[0] === '#' ? $(t, phone) : $(`[data-a="${t}"]`, phone))?.classList.add('tap'); }
}
let playing = 0;
const autoBtn = $('#auto'), stopAuto = () => { clearInterval(playing); playing = 0; autoBtn.textContent = 'Show me'; };
autoBtn.onclick = () => {
  if (playing) return stopAuto(); if (stepNow() === 5) { D.done = 0; D.items = []; D.sliced = null; D.looked = false; D.sheet = null; D.page = 'printers'; paint(); }
  autoBtn.textContent = 'Stop'; if (innerWidth < 900) phone.scrollIntoView({ block: 'center', behavior: 'smooth' });
  playing = setInterval(() => { const n = stepNow(); if (n === 5) return stopAuto(); if (D.busy) return; if (D.sheet && D.sheet.is !== 'start') return act('shut'); if (n === 2 && D.page === 'slice') { const r = $('#r-layer', phone); let k = 0; const N = layersOf(), go = setInterval(() => { k++; const v = Math.round(N * (0.5 + 0.5 * Math.cos(k / 16 * Math.PI))) || 1; if (!r.isConnected || k > 32) return clearInterval(go); r.value = v; r.dispatchEvent(new Event('input', { bubbles: true })); }, 45); return; } const t = STEPS[n][2](); if (t && t[0] !== '#') act(t); }, 1700);
};
phone.addEventListener('pointerdown', () => playing && stopAuto());
