import {FilesetResolver, ObjectDetector, PoseLandmarker} from './vision_bundle.mjs';

const etat = document.getElementById('etat');
const canvas = document.getElementById('vue');
const pont = window.Android;
// En dessous de cette hauteur (en pixels), les points placés sur une personne ne sont pas exploitables.
const HAUTEUR_MIN = 150;
const LIENS = [[11,12],[11,13],[13,15],[12,14],[14,16],[11,23],[12,24],[23,24],[23,25],[25,27],[24,26],[26,28],[27,31],[28,32]];
let image = null, poses = [], choisie = 0;

const vu = q => q[2] >= 0.5 && q[0] >= 0 && q[1] >= 0 && q[0] <= image.naturalWidth && q[1] <= image.naturalHeight;
const epaules = p => ({x: (p[11][0] + p[12][0]) / 2, y: (p[11][1] + p[12][1]) / 2});

function dessiner() {
  const g = canvas.getContext('2d');
  canvas.width = image.naturalWidth; canvas.height = image.naturalHeight;
  g.drawImage(image, 0, 0);
  const t = Math.max(14, Math.round(Math.max(canvas.width, canvas.height) / 40));
  poses.forEach((p, n) => {
    const actif = n === choisie;
    g.strokeStyle = actif ? '#22E6F2' : '#B8C0D8'; g.fillStyle = actif ? '#FFD23F' : '#B8C0D8';
    g.lineWidth = Math.max(2, t / (actif ? 4 : 8));
    for (const [a, b] of LIENS) if (vu(p[a]) && vu(p[b])) {
      g.beginPath(); g.moveTo(p[a][0], p[a][1]); g.lineTo(p[b][0], p[b][1]); g.stroke();
    }
    for (let i = 11; i < 33; i++) if (vu(p[i])) { g.beginPath(); g.arc(p[i][0], p[i][1], t / 4, 0, 7); g.fill(); }
    if (poses.length > 1) {
      const c = epaules(p);
      g.font = 'bold ' + Math.round(t * 1.4) + 'px sans-serif'; g.textAlign = 'center';
      g.fillText(String(n + 1), c.x, c.y - t);
    }
  });
}

window.select = n => { if (n >= 0 && n < poses.length) { choisie = n; dessiner(); } };

/** Pour chaque personne détectée, place les points du corps sur la zone découpée autour d'elle. */
function analyser(detecteur, modele) {
  const boites = detecteur.detect(image).detections.map(d => d.boundingBox)
    .sort((a, b) => b.width * b.height - a.width * a.height);
  const trouvees = [];
  for (const b of boites.slice(0, 5)) {
    const mx = b.width * 0.15, my = b.height * 0.1;
    const x = Math.max(0, Math.floor(b.originX - mx)), y = Math.max(0, Math.floor(b.originY - my));
    const w = Math.min(image.naturalWidth - x, Math.ceil(b.width + 2 * mx)), h = Math.min(image.naturalHeight - y, Math.ceil(b.height + 2 * my));
    if (b.height < HAUTEUR_MIN || w < 40) continue;
    const zone = document.createElement('canvas'); zone.width = w; zone.height = h;
    zone.getContext('2d').drawImage(image, x, y, w, h, 0, 0, w, h);
    let meilleure = null, score = 0;
    for (const points of modele.detect(zone).landmarks) {
      const p = points.map(l => [x + l.x * w, y + l.y * h, l.visibility ?? 0]);
      if (!vu(p[11]) || !vu(p[12])) continue;
      const c = epaules(p);
      // La pose doit appartenir à la personne détectée, pas à une voisine ou au décor.
      if (c.x < b.originX || c.x > b.originX + b.width || c.y < b.originY || c.y > b.originY + b.height) continue;
      const s = p.filter(q => q[0] >= b.originX && q[0] <= b.originX + b.width && q[1] >= b.originY && q[1] <= b.originY + b.height).length;
      if (s > score) { score = s; meilleure = p; }
    }
    if (!meilleure) continue;
    const c = epaules(meilleure);
    const largeur = p => Math.hypot(p[11][0] - p[12][0], p[11][1] - p[12][1]);
    const doublon = trouvees.some(p => { const o = epaules(p); return Math.hypot(o.x - c.x, o.y - c.y) < 0.5 * Math.max(largeur(p), largeur(meilleure)); });
    if (!doublon) trouvees.push(meilleure);
  }
  trouvees.sort((a, b) => epaules(a).x - epaules(b).x);
  return {persons: boites.length, poses: trouvees};
}

async function demarrer() {
  try {
    const fichiers = await FilesetResolver.forVisionTasks('./wasm');
    const detecteur = await ObjectDetector.createFromOptions(fichiers,
      {baseOptions: {modelAssetPath: 'objets.tflite'}, scoreThreshold: 0.5, maxResults: 10, categoryAllowlist: ['person']});
    const modele = await PoseLandmarker.createFromOptions(fichiers,
      {baseOptions: {modelAssetPath: 'posture.task', delegate: 'CPU'}, runningMode: 'IMAGE', numPoses: 2});
    etat.textContent = 'Analyse de la photo…';
    image = new Image();
    image.src = 'photo.jpg?v=' + encodeURIComponent(new URLSearchParams(location.search).get('v') || '0');
    await image.decode();
    const r = analyser(detecteur, modele);
    poses = r.poses;
    etat.style.display = 'none'; canvas.style.display = 'block';
    dessiner();
    const arrondi = v => Math.round(v * 1000) / 1000;
    pont.onResult(JSON.stringify({persons: r.persons, width: image.naturalWidth, height: image.naturalHeight,
      poses: poses.map(p => p.map(q => q.map(arrondi)))}));
  } catch (e) {
    const message = 'L’analyse n’a pas pu démarrer. Mettez à jour « Android System WebView » puis réessayez. Détail : ' + String(e && e.message || e).slice(0, 200);
    etat.style.display = 'block'; etat.textContent = message;
    pont.onError(message);
  }
}
demarrer();
