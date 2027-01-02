// Puts the app itself in the phone: app/, built from nozzlewise-web/. Where that can't run, the phone that phone.js draws stays.
(() => {
const $ = q => document.querySelector(q), stage = $('.stage'), old = $('#phone'), beside = $('#beside'), auto = $('#auto'), poke = $('#poke');
const note = document.querySelector('.say .tiny'), was = 'The phone works. Tap anything on it: the printer is pretend, so nothing can go wrong. Times and weights are examples.';
const can = () => { try {
  if (navigator.connection?.saveData || sessionStorage.demo === 'simple') return false;
  // It was still loading when the page went away: perhaps the browser gave up on it.
  if (sessionStorage.demo === 'loading') return false;
  return 'DecompressionStream' in self && WebAssembly.validate(new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0])) && !!document.createElement('canvas').getContext('webgl2');
} catch { return false; } };
let frame, box, ready = false, step = 0, page = '', hint = null, since = 0, next = [];
const keep = v => { try { v ? sessionStorage.demo = v : sessionStorage.removeItem('demo'); } catch {} };
const say = m => ready ? frame.contentWindow.postMessage(m, location.origin) : next.push(m);

const STEPS = [
  ['Pick a model', 'Open the 3Drop tab and tap a sample. In the real app, you search model sites there.'],
  ['Slice it', 'Change anything you want first, or just tap Slice.'],
  ['Look inside, then send it', 'Slide through the layers. Send to Snapmaker U1 checks the loaded filament before it starts.'],
  ['Watch it print', 'In the 3D view, what is done shows in your colors and the rest like glass.'],
];
function coach() {
  const dots = `<div class="steps" aria-hidden="true">${STEPS.map((_, i) => `<i class="${i < step ? 'on' : i === step ? 'now' : ''}"></i>`).join('')}</div>`, [a, b] = hint || STEPS[step];
  const h = (hint ? '' : dots) + `<b>${a}</b><p>${b}</p>`; if ($('#coach').innerHTML !== h) $('#coach').innerHTML = h;
}
// What a button opens, and where to tap then.
const JUMP = {
  'In the slicer': {
    'Paint a model': ['open:owl', 'Tap Paint colors, pick a color and draw on the owl.'],
    'Cut it in two with pins': ['open:hook', 'Scroll down and tap Cut, then switch on Pins.'],
    'Put supports under it': ['open:hook', 'Scroll down to Supports, pick Tree and tap Slice.'],
    'Mix a new color': ['open:vase', 'Tap Mix a color and pick two or three spools.'],
    'Fill the plate': ['open:planter', 'Scroll down to Copies and tap +, or add another model.'],
    'See speed and heat in colors': ['open:vase', 'Tap Slice, then tap Color by under the layers and pick Speed.'],
    'Look at the infill': ['open:knob', 'Tap Slice, then pull the layer slider to the left.'],
    'Move the prime tower': ['open:egg', 'Tap Move, then drag the purple square on the plate.'],
    'Lay it on another side': ['open:hook', 'Tap Lay on a face, then tap a side of the hook.'],
    'Change just one part': ['open:knob', 'Scroll down and tap Modifiers, then drag the shape over the part.'],
    'Add your own filament': ['go:slice', 'Tap the name beside Filament, then Add filament at the top.'],
    'Print a temperature tower': ['go:slice', 'Scroll down to Calibration prints, tap Show them, then Temperature tower.'],
    'Vase mode': ['open:vase', 'Scroll down to Advanced settings, then Surface.'],
  },
  'On the printer': {
    'Watch a print in 3D': ['go:printer/u1', 'Drag to turn it, and use the slider to go back to earlier layers.'],
    'Change a filament': ['go:printer/u1', 'Scroll down to the toolheads and tap one.'],
    'Move the printer': ['go:printer/u1', 'Tap Control at the bottom.'],
  },
};
function simple() {
  if (!old.hidden && !box) return; removeEventListener('message', hear); box?.remove(); box = null; old.hidden = false; auto.hidden = false; beside.textContent = ''; note.textContent = was;
  poke.innerHTML = plain.chips; poke.onclick = plain.jumps; window.dressed = null; plain.start();
}
function hear(e) {
  if (e.source !== frame.contentWindow || typeof e.data !== 'string') return;
  if (e.data === 'nozzlewise-failed') { keep('simple'); simple(); }
  else if (e.data === 'nozzlewise-ready') { ready = true; keep(); next.splice(0).forEach(say); beside.innerHTML = '<a href="app/">Open it on a page of its own</a>'; }
  else if (e.data.startsWith('nozzlewise-step:')) { const [, s, p] = e.data.split(':'); if (+s !== step && Date.now() - since > 4000) hint = null; step = +s; page = p; coach(); }
}
function real() {
  keep('loading'); old.hidden = true; auto.hidden = true; wearing('Original'); window.dressed = t => say('look:' + t); addEventListener('message', hear);
  box = document.createElement('div'); box.className = 'phone real'; frame = document.createElement('iframe'); frame.title = 'The app, with a pretend printer'; frame.src = 'app/'; box.append(frame); stage.prepend(box);
  // The app is laid out for a phone's width. In less room it is drawn smaller, not squeezed.
  const fit = () => { const s = Math.min(1, box.clientWidth / 392); frame.style.cssText = s < 1 ? `width:${100 / s}%;height:${100 / s}%;transform:scale(${s});transform-origin:0 0` : ''; }; fit(); addEventListener('resize', fit);
  beside.innerHTML = '<button type="button">Takes too long? Use the simple demo</button>'; beside.firstChild.onclick = () => { keep('simple'); simple(); };
  poke.innerHTML = Object.entries(JUMP).map(([t, l]) => `<h3>${t}</h3><div class="chips">${Object.keys(l).map(k => `<button type="button">${k}</button>`).join('')}</div>`).join('');
  poke.onclick = e => { const k = e.target.tagName === 'BUTTON' && e.target.textContent, j = k && Object.assign({}, ...Object.values(JUMP))[k]; if (!j) return; say(j[0]); since = Date.now(); hint = [k, j[1]]; coach();
    const c = $('#coach').getBoundingClientRect(); if (c.top < 60 || box.getBoundingClientRect().bottom > innerHeight + 200) (innerWidth < 900 ? $('#coach') : box).scrollIntoView({ block: innerWidth < 900 ? 'start' : 'center', behavior: 'smooth' }); };
  coach();
}
addEventListener('pagehide', () => { if (box && !ready) keep(); });
if (can()) { if (document.readyState === 'complete') real(); else { old.hidden = true; coach(); addEventListener('load', real); } } else plain.start();
})();
