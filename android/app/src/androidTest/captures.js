// Fabrique les deux captures d'écran d'essai (assets/capture1.png et capture2.jpg), à la manière d'un lecteur de
// musique qui affiche les paroles : barre d'état, titre et artiste, rangée d'onglets, paroles, barre de navigation.
// Chanson inventée pour les essais. À relancer avec « node captures.js » (Playwright) quand on change une capture.
const path = require('path');
const { chromium } = require('playwright');
const song = [
  ['Morning on the river', 'Light across the water', 'I row against the current and I sing to keep the time', 'The valley wakes up slowly'],
  ['Oh, carry me home', 'Carry me home tonight', 'Oh, carry me home', 'The river knows the way'],
  ['Evening on the river', 'Stars across the water', 'The oars are getting heavy but the song is keeping time', 'The valley falls asleep'],
  ['Oh, carry me home', 'Carry me home tonight', 'Oh, carry me home', 'The river knows the way'],
];
const page = (stanzas, clock, cutTop, tabs) => `<!doctype html><html><head><meta charset="utf-8"><style>
  body{margin:0;width:1080px;height:2340px;background:#0f0f0f;color:#fff;font-family:"DejaVu Sans","Liberation Sans",sans-serif;overflow:hidden;position:relative}
  .status{position:absolute;top:0;left:0;right:0;height:96px;display:flex;justify-content:space-between;align-items:center;padding:0 56px;font-size:38px;font-weight:600}
  .head{position:absolute;top:96px;left:0;right:0;height:190px;background:#0f0f0f;display:flex;align-items:center;padding:0 56px;gap:36px;z-index:2}
  .cover{width:120px;height:120px;border-radius:10px;background:linear-gradient(135deg,#36506b,#7a4b2a)}
  .t{font-size:44px;font-weight:700}.a{font-size:36px;color:#aaa;margin-top:8px}
  .tabs{position:absolute;top:286px;left:0;right:0;height:110px;background:#0f0f0f;display:flex;justify-content:space-around;align-items:center;font-size:32px;letter-spacing:2px;color:#aaa;z-index:2;border-bottom:2px solid #333}
  .tabs b{color:#fff}
  .lyr{position:absolute;top:${cutTop ? 336 : 440}px;left:56px;width:900px;font-size:62px;font-weight:700;line-height:118px}
  .st{margin-bottom:110px}
  .nav{position:absolute;bottom:0;left:0;right:0;height:120px;background:#0f0f0f;display:flex;justify-content:space-around;align-items:center;font-size:54px;color:#ddd;z-index:2}
</style></head><body>
<div class="status"><span>${clock}</span><span>80 %</span></div>
<div class="head"><div class="cover"></div><div><div class="t">Carry Me Home</div><div class="a">The River Band</div></div></div>
<div class="tabs"><span>${tabs[0]}</span><b>${tabs[1]}</b><span>${tabs[2]}</span></div>
<div class="lyr">${stanzas.map(s => `<div class="st">${s.map(l => `<div>${l}</div>`).join('')}</div>`).join('')}</div>
<div class="nav"><span>|||</span><span>O</span><span>&lt;</span></div>
</body></html>`;
(async () => {
  const out = path.join(__dirname, 'assets');
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1080, height: 2340 }, deviceScaleFactor: 1 });
  // capture 1 : du début jusqu'au milieu, onglets en anglais
  await p.setContent(page(song.slice(0, 3), '12:13', false, ['UP NEXT', 'LYRICS', 'RELATED']));
  await p.screenshot({ path: path.join(out, 'capture1.png') });
  // capture 2 : reprend trois lignes plus haut, la première à moitié cachée par l'en-tête ; onglets en français
  await p.setContent(page([song[1].slice(1), song[2], song[3]], '12:14', true, ['À SUIVRE', 'PAROLES', 'SIMILAIRES']));
  await p.screenshot({ path: path.join(out, 'capture2.jpg'), type: 'jpeg', quality: 88 });
  await b.close();
})();
