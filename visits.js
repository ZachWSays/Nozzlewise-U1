// Counts what people try, for the owner's private GoatCounter page: no cookies, and nothing shows. The download buttons say it themselves, with data-goatcounter-click.
(() => {
const sent = new Set(), $ = q => document.querySelector(q);
const count = (path, title) => { if (sent.has(path) || !window.goatcounter?.count) return; sent.add(path); window.goatcounter.count({ path, title, event: true }); };
const demo = () => count('demo', 'Used the demo');
// A tap inside the app's frame stays in there; the page only notices that the frame now has the attention.
addEventListener('blur', () => setTimeout(() => { if ($('.stage').contains(document.activeElement) && document.activeElement.tagName === 'IFRAME') demo(); }));
$('#phone').addEventListener('pointerdown', demo);
$('#auto').addEventListener('click', () => { demo(); count('demo-show-me', 'Demo: Show me'); });
$('#poke').addEventListener('click', e => { const b = e.target.closest('button'); if (!b) return; demo(); const t = b.textContent.trim(); count('demo-' + t.toLowerCase().replace(/[^a-z0-9]+/g, '-'), 'Demo: ' + t); });
})();
