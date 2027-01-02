{
// ---------- jump to something ----------
const open2 = (id, f, top) => () => { A.get(id); f?.(); return top ?? 0; };
const cutIt = (L, f) => () => { f(); D.sliced = 1; D.layers = true; D.layer = Math.round(layersOf() * L); D.looked = true; };
const begin = f => { A.ask(); A.start(); f?.(); };
const hue = (i, o) => { const g = i.g; for (let t = 0; t < g.K.length; t++) { const q = i.m.P, x = q[t * 9], y = q[t * 9 + 1], z = q[t * 9 + 2], k = o(Math.abs(x), y, z); if (k !== undefined) { let n = i.cols.indexOf(k); if (n < 0) n = i.cols.push(k) - 1; i.m.K[t] = g.K[t] = n + 1; } } g.v++; };
const dyed = () => hue(it(), (x, y, z) => y < -11.7 && Math.hypot(x - 5.3, z - 38.5) < 3 && y < -14.6 ? 2 : y < -11 && Math.hypot(x - 5.9, z - 38.5) < 6.2 ? 1 : z < 4.5 && y < -9 || Math.hypot(x, z - 33.2) < 2.6 && y < -14 ? 1 : undefined);
const JUMP = {
  'In the slicer': {
    'Paint a model': open2('owl', () => { dyed(); A.paint(); B.ink = 3; B.tool = 'fill'; }),
    'Cut it in two with pins': open2('hook', () => { A.cut(); C.at = 24; A.pins(); }),
    'Put supports under it': open2('hook', cutIt(.8, () => { D.sup.on = 'Tree'; D.open.sup = true; }), 250),
    'Supports in another color': open2('hook', cutIt(.81, () => { D.sup.on = 'Normal'; D.sup.face = 3; D.open.sup = true; }), 9999),
    'Paint where supports go': open2('hook', () => { D.sup.on = 'Tree'; A.marks(); B.tool = 'fill'; }),
    'Mix a new color': open2('vase', () => { A.mix('map.0.0'); D.sheet.share = new Map([[1, 1], [3, 1]]); }),
    'Fill the plate': open2('planter', () => { D.adding = true; A.get('egg'); D.adding = true; A.get('knob'); A.more('copies'); A.more('copies'); D.adding = true; A.get('hook'); D.mode = 'Move'; D.undo = []; }),
    'Look at the infill': open2('knob', cutIt(.56, () => { D.set.fill = 25; D.open.basic = true; })),
    'Move the prime tower': open2('planter', () => { D.tow.kind = 'Ribbed'; D.mode = 'Move'; }),
    'Lay it on another side': open2('hook', () => { D.mode = 'Lay on a face'; }),
    'All the settings': open2('planter', () => { D.open = { basic: true, adv: true, a1: true, a2: true, a3: true }; }, 9999),
  },
  'On the printer': {
    'Skip one that failed': open2('knob', cutIt(1, () => { for (let i = 0; i < 3; i++) A.more('copies'); }), 0),
    'Change a filament': () => { D.page = 'printer'; D.tab = 'print'; D.sheet = { is: 'tool', n: 0 }; },
    'Pick the wrong filament': open2('planter', () => { D.sliced = 1; A.ask(); D.sheet.f.route[1] = 2; }),
    'Move the printer': () => { D.page = 'printer'; D.tab = 'control'; },
  },
};
{ const k = JUMP['On the printer'], f = k['Skip one that failed']; k['Skip one that failed'] = () => { f(); begin(() => { D.job.t = .45; D.solid = true; D.sheet = { is: 'skip' }; }); }; }
$('#poke').innerHTML = Object.entries(JUMP).map(([t, l]) => `<h3>${t}</h3><div class="chips">${Object.keys(l).map(k => `<button type="button">${k}</button>`).join('')}</div>`).join('');
$('#poke').onclick = e => { const f = e.target.tagName === 'BUTTON' && Object.assign({}, ...Object.values(JUMP))[e.target.textContent]; if (!f) return; if (playing) stopAuto(); D.sheet = null; D.sub = null; D.adding = false; D.job = null; const top = f(); paint(); if (D.page === 'slice') $('.body', phone).scrollTop = top; const r = phone.getBoundingClientRect(); if (r.top < 60 || r.bottom > innerHeight + 200) phone.scrollIntoView({ block: 'center', behavior: 'smooth' }); };


// ---------- features ----------
const F = [
  ['Watch', 'Watch the print grow in 3D', 'What is done shows in your loaded colors, the rest like glass. Turn it, or slide back to earlier layers.', 'live-3d'],
  ['Watch', 'Camera, full screen with zoom', 'Real video on paxx12\'s firmware, pictures up to about four a second on Snapmaker\'s own.', 'full-screen-camera'],
  ['Watch', 'Alerts when it needs you', 'When a print finishes, pauses or goes wrong, or filament has to be pulled out. They come from your phone, so it has to be on and connected.', 'it-calls-you'],
  ['Watch', 'Spaghetti check', 'Looks at the camera picture every 20 seconds, on the phone itself. It misses some failures, so it\'s a second pair of eyes. It can pause the print if you turn that on.', 'cover'],
  ['Watch', 'Print history and maintenance', 'Print something again from the history, and get reminders that count printing hours.', 'hold-the-printer'],
  ['Watch', 'Home screen widget', 'Progress and finishing time without opening the app.', 'cover'],
  ['Control', 'Load and unload filament', 'Tap a toolhead, then Load or Unload. The U1\'s own feeders do the rest.', 'tap-a-toolhead'],
  ['Control', 'Filaments sorted by brand', 'Generic, Snapmaker, Polymaker, Elegoo, Overture, SUNLU, eSUN, Bambu Lab, Prusament, Creality and more, with a search.', 'filaments-by-brand'],
  ['Control', 'Skip a part that failed', 'Leave out one object and the rest of the plate keeps printing.', 'skip-objects'],
  ['Control', 'Nozzles from 0.2 to 0.8 mm', 'Tap a toolhead and say which size is fitted. The slicer\'s layer heights, speeds and filaments follow.', 'nozzle-size'],
  ['Control', 'All of the U1\'s calibrations', 'Sorted by how much they need you, and the app leads you through the ones that do.', 'calibration'],
  ['Control', 'Speed, flow, fans and temperature', 'Change them during a print. Top cover fans and the light are there too.', 'tap-a-toolhead'],
  ['Control', 'Spoolman', 'Pick a spool from your own list and see the grams left. On paxx12\'s firmware.', 'spoolman'],
  ['Control', 'DragonBreath and chamber heat', 'Set the chamber temperature and switch the filter. On paxx12\'s firmware, once it\'s set up there.', 'your-own-layout'],
  ['Slice', 'From search to print', 'Find a model, match its colors to your spools, check the layers and send it.', 'search-to-print'],
  ['Slice', 'Download a whole kit', 'Get many files at once, then tick which ones go on this plate.', 'download-a-kit'],
  ['Slice', 'Move, copy and arrange models', 'Drag each one, or tap Arrange. Two that stand too close turn red.', 'move-models'],
  ['Slice', 'Arrange with one tap', 'Everything neatly spaced, with Undo to go back.', 'arrange'],
  ['Slice', 'Paint colors on a model', 'Use the spools you have loaded, by brush or a whole face at a time.', 'paint-colors'],
  ['Slice', 'Mix a color you don\'t have', 'Two or three spools take turns layer by layer. It takes about twice as long, so try it small first.', 'mix-a-color'],
  ['Slice', 'Supports from another filament', 'Only the layer that touches the model, if you like. With two that don\'t stick to each other, such as PETG and PLA, it leaves no gap between them.', 'support-materials'],
  ['Slice', 'Paint where supports go', 'Blue where you want them, red where you don\'t.', 'paint-supports'],
  ['Slice', 'Prime tower you can move', 'Drag it, choose its shape and which nozzle prints its outside, or switch it off.', 'prime-tower'],
  ['Slice', 'Change just one part of a model', 'Put a shape over it for more infill or walls, another filament, a hole, or its own supports.', 'modifiers'],
  ['Slice', 'Your own filaments', 'Add one under any name, tune it with small test prints, and have it on all your devices if you like.', 'own-filament'],
  ['Slice', 'Color the layers', 'See the speed, flow, temperature, fan, layer time and more of every line, like in Orca.', 'layer-colors'],
  ['Slice', 'Calibration prints', 'Print a temperature tower, tap the part that came out best, and the app saves it for that filament. Eight more tests are there too.', 'calibration-prints'],
  ['Slice', 'Cut a model in two', 'With pins to line the halves up again.', 'cut-a-model'],
  ['Slice', 'Lay flat, mirror and stretch', 'The tools are right under the model.', 'model-tools'],
  ['Slice', 'Screw holes without supports', 'Counterbore holes get a thin layer that you push or drill out.', 'counterbore-holes'],
  ['Slice', 'Basic settings', 'Layer height, walls, top and bottom layers, infill and its pattern, brim and seam.', 'print-settings'],
  ['Slice', 'Advanced settings', 'Speed, temperatures and more. What you changed turns purple, and your presets stay as they are.', 'advanced-settings'],
  ['Slice', 'Ironing, fuzzy skin and vase mode', 'Surface options, folded away until you want them.', 'surface-settings'],
  ['Slice', 'Choose nozzles without slicing again', 'Pick which nozzle prints each color in the window before a print starts.', 'choose-nozzles'],
  ['Slice', 'Checks before every print', 'Another material, an empty nozzle or the wrong nozzle size: it tells you first.', 'nozzle-checks'],
  ['Make it yours', 'Your own layout', 'Drag the boxes on the printer\'s page into your order and make them wide or narrow.', 'your-own-layout'],
  ['Make it yours', 'Themes and your own photo', 'Fourteen themes, or your own colors, font and background picture.', 'themes'],
  ['Make it yours', 'Reorder the slicer', 'Put the settings you use most at the top.', 'slice-order'],
  ['Make it yours', 'The same app on your computer', 'In a window on Windows 10 and 11, Mint, Ubuntu, Debian, Fedora, openSUSE and Arch.', 'linux'],
];
let cat = 'All', sel = F[0], q = '', every = false;
const cats = ['All', ...new Set(F.map(f => f[0]))], pic = f => `<img src="img/${f[3]}.jpg" alt="${f[1]}: ${f[2].replace(/"/g, '')}" loading="lazy" ${f[3] === 'linux' ? '' : 'width="864" height="1080"'}>`;
function features() {
  const l = F.filter(f => (cat === 'All' || f[0] === cat) && q.split(/\s+/).every(w => (f[1] + ' ' + f[2]).toLowerCase().includes(w)));
  if (l.length && !l.includes(sel)) sel = l[0];
  $('#cats').innerHTML = cats.map(c => `<button type="button" class="${c === cat ? 'on' : ''}" aria-pressed="${c === cat}">${c}</button>`).join('');
  $('#list').innerHTML = l.map(f => `<button type="button" data-i="${F.indexOf(f)}" class="${f === sel ? 'on' : ''}" aria-pressed="${f === sel}"><b>${f[1]}</b></button>${f === sel ? `<div class="more"><p>${f[2]}</p>${pic(f)}</div>` : ''}`).join('') || '<p>Nothing by that name. If you miss something, <a href="https://github.com/ZachWSays/Nozzlewise-U1/issues">ask for it on GitHub</a>.</p>';
  const few = !every && !q && cat === 'All'; $('#list').classList.toggle('cutoff', few); $('#all').hidden = !few; $('#all').textContent = `Show all ${F.length}`;
  $('#shot').innerHTML = l.length ? `<p>${sel[2]}</p>${pic(sel)}` : '';
}
$('#cats').onclick = e => { if (e.target.tagName === 'BUTTON') { cat = e.target.textContent; features(); } };
$('#list').onclick = e => { const b = e.target.closest('button'); if (b) { const y = b.getBoundingClientRect().top; sel = F[b.dataset.i]; features(); const n = $(`#list [data-i="${b.dataset.i}"]`); scrollBy({ top: n.getBoundingClientRect().top - y, behavior: 'instant' }); n.focus({ preventScroll: true }); } };
$('#all').onclick = () => { every = true; features(); };
$('#q').oninput = e => { q = e.target.value.toLowerCase().trim(); features(); };

// ---------- themes: text, page, box, accent, font ----------
const T = {
  Vice: ['#fff1fb', '#170b36', '#2a1652', '#ff5cab', '', 'linear-gradient(#170b36,#3a1460 45%,#85265f 78%,#bc4a1a)'], Seventies: ['#fff6e6', '#412e27', '#2a1b16', '#e5bc10', 'Capra', 'radial-gradient(90% 30% at 10% 30%,#bc4a19 99%,#0000),radial-gradient(80% 26% at 95% 62%,#8b6613 99%,#0000),radial-gradient(70% 22% at 20% 92%,#487480 99%,#0000),#412e27'], Glass: ['#ffffff', '#062350', '#0a2c56', '#9adbff', '', 'linear-gradient(115deg,#04152f 20%,#1f70b5 42%,#083266 52%,#187688 70%,#04152f)'], Island: ['#4e3a2a', '#a6e0ec', '#fffae8', '#197a6b', 'Nunito', 'linear-gradient(#a6e0ec,#e2f7f0 58%,#a4d783 58.200%)'], Arcade: ['#f6f5ff', '#0b0b1e', '#1a1a3c', '#55f0b0', 'Jersey', 'linear-gradient(#0b0b1e,#231a55 70%,#33297a 70.200%)'], Quest: ['#faf3de', '#0d211f', '#16342d', '#f2cc58', 'Cinzel', 'linear-gradient(#0d211f,#2b6152 62%,#1e5234 62.200%)'],
  Original: ['#2b2320', '#f4eef8', '#fbf7fd', '#6b4a3a'], Graphite: ['#eceef0', '#17191c', '#24282d', '#6fb7ff'], Black: ['#f2f2f2', '#000000', '#161616', '#ff9f43'], Workshop: ['#e8f2ec', '#12201b', '#1d3029', '#f2c14e'], Blueprint: ['#eaf2ff', '#10294a', '#1a3a64', '#ffd166'], Daylight: ['#1d2321', '#e9edeb', '#ffffff', '#0b6e4f'], 'Material dark': ['#e6e0e9', '#141218', '#211f26', '#d0bcff'], 'Material light': ['#1d1b20', '#fef7ff', '#f3edf7', '#6750a4'],
};
let theme = 'Material light';
const lum = h => rgb(h).reduce((s, v, i) => s + v * [.3, .59, .11][i], 0);
function wear(el, t) { const [text, bg, box, a, f, art] = T[t]; for (const [k, v] of [['--t', text], ['--bg', art || bg], ['--box', box], ['--a', a], ['--on', lum(a) > .55 ? '#17111f' : '#fff'], ['--f', f || ''], ['--ok', lum(bg) < .5 ? '#7fdc9b' : '#1b7a3d']]) v ? el.style.setProperty(k, v) : el.style.removeProperty(k); el.dataset.dark = lum(bg) < .5 ? '1' : '0'; }
function themes() {
  $('#themes').innerHTML = Object.entries(T).map(([n, t]) => `<button type="button" class="${n === theme ? 'on' : ''}" aria-pressed="${n === theme}" data-t="${n}"><span class="sw" style="background:${t[5] || t[1]};--t:${t[0]};--a:${t[3]}"><i style="background:${t[2]}"></i></span>${n}</button>`).join('');
  wear(phone, theme); wear($('#mini'), theme); look();
}
$('#themes').onclick = e => { const b = e.target.closest('button'); if (b) { theme = b.dataset.t; themes(); window.dressed?.(theme); } };
$('#mini').innerHTML = bar('Snapmaker U1', 'Printing') + `<div class="body"><div class="box"><div class="big">${mainPic('planter')}<span><strong>62%</strong><br>Twisted planter</span></div><div class="prog"><i style="width:62%"></i></div><div class="trio"><span>Left<b>34 min</b></span><span>Done at<b>3:22 PM</b></span><span>Layer<b>124 of 200</b></span></div></div><div class="pair"><span class="p">Pause</span><span class="p w">Cancel</span></div>${headBox().replace(/<button/g, '<button tabindex="-1"').replace(' id="heads"', '').replace(/ id="t\d"/g, '')}</div>`;

// ---------- will it work ----------
const dev = ['Android phone', 'iPhone', 'Windows computer', 'Linux computer', 'Mac'], fw = ['Snapmaker\'s own firmware', 'paxx12\'s extended firmware', 'I don\'t know'];
let d = 0, w = 0;
function setup() {
  const chips = (l, n) => l.map((x, i) => `<button type="button" class="${i === n ? 'on' : ''}" aria-pressed="${i === n}" data-i="${i}">${x}</button>`).join('');
  $('#dev').innerHTML = chips(dev, d); $('#fw').innerHTML = chips(fw, w); const ok = d === 0 || d === 2 || d === 3, li = [];
  if (d === 0) li.push([1, 'Android 8 or newer on a 64-bit ARM phone, which is nearly all of them']);
  if (d === 2) li.push([1, 'Windows 10 or 11, 64-bit'], [1, 'Slicing uses OrcaSlicer, which the app gets for you with a button'], [0, 'The installer isn\'t signed yet, so Windows warns you first. Click More info, then Run anyway']);
  if (d === 3) li.push([1, 'Packages for Mint, Ubuntu, Debian, Fedora, openSUSE and Arch, and an AppImage for others'], [1, 'Slicing uses OrcaSlicer, which the app gets for you with a button']);
  if (d === 1) li.push([0, 'There is no iPhone version'], [1, 'An Android phone or a Windows or Linux computer in the house will do']);
  if (d === 4) li.push([0, 'There is no Mac version'], [1, 'The app does it all on an Android phone, without a computer']);
  if (ok) {
    li.push([1, 'Slicing, printing, filament and calibration, without an account']);
    if (w === 1) li.push([1, 'Real video from the camera, and a USB camera if you have one'], [1, 'Spoolman and chamber heaters, once they are on in the firmware'], [1, 'Remote access through the firmware\'s own Tailscale']);
    else li.push([1, 'Camera pictures, up to about four a second'], [1, 'Remote access, if you let the app install Tailscale on the printer'], [0, 'Spoolman, USB cameras and chamber heaters need paxx12\'s firmware']);
    if (w === 2) li.push([1, 'Never installed other firmware? Then you have Snapmaker\'s own, and that\'s fine']);
  }
  $('#answer').innerHTML = `<b>${ok ? 'Yes, it works' : 'Not on that one'}</b><ul>${li.map(([y, t]) => `<li class="${y ? '' : 'no'}">${t}</li>`).join('')}</ul>`;
}
$('#dev').onclick = e => { if (e.target.dataset.i) { d = +e.target.dataset.i; setup(); } }; $('#fw').onclick = e => { if (e.target.dataset.i) { w = +e.target.dataset.i; setup(); } };

D.set = fresh(); features(); themes(); setup();
// The phone drawn by this page is for browsers that can't run the app itself: see real.js.
window.plain = { start() { paint(); requestAnimationFrame(tick); }, jumps: $('#poke').onclick, chips: $('#poke').innerHTML };
window.wearing = n => { if (n) { theme = n; themes(); } return theme; };
}
