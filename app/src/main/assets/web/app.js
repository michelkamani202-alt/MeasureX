import {FilesetResolver, ObjectDetector} from './vision_bundle.mjs';
import {FR} from './fr.js';

const etat = document.getElementById('etat');
const canvas = document.getElementById('vue');
const pont = window.Android;
let min = 0.5, tout = null, image = null;

function erreur(message) {
  etat.style.display = 'block'; etat.textContent = message;
  pont.onError(message);
}

function dessiner() {
  if (!tout) return;
  const g = canvas.getContext('2d');
  canvas.width = image.naturalWidth; canvas.height = image.naturalHeight;
  g.drawImage(image, 0, 0);
  const gardes = tout.filter(d => d.score >= min);
  const t = Math.max(14, Math.round(Math.max(canvas.width, canvas.height) / 40));
  g.lineWidth = Math.max(2, t / 5); g.font = 'bold ' + t + 'px sans-serif'; g.textBaseline = 'top';
  for (const d of gardes) {
    g.strokeStyle = '#39E75F'; g.strokeRect(d.x, d.y, d.w, d.h);
    const s = d.nom + ' ' + Math.round(d.score * 100) + ' %';
    const w = g.measureText(s).width + 8;
    const x = Math.max(0, Math.min(d.x, canvas.width - w)), y = Math.max(0, d.y - t - 6);
    g.fillStyle = '#39E75F'; g.fillRect(x, y, w, t + 6);
    g.fillStyle = '#06230D'; g.fillText(s, x + 4, y + 3);
  }
  pont.onResult(JSON.stringify(gardes.map(d => ({nom: d.nom, score: d.score}))));
}

window.setMin = v => { min = v; dessiner(); };

async function demarrer() {
  const params = new URLSearchParams(location.search);
  const m = parseFloat(params.get('min'));
  if (m > 0 && m < 1) min = m;
  try {
    const fichiers = await FilesetResolver.forVisionTasks('./wasm');
    const detecteur = await ObjectDetector.createFromOptions(fichiers,
      {baseOptions: {modelAssetPath: 'objets.tflite'}, scoreThreshold: 0.3, maxResults: 20});
    etat.textContent = 'Analyse de la photo…';
    image = new Image(); image.src = 'photo.jpg?v=' + encodeURIComponent(params.get('v') || '0');
    await image.decode();
    tout = detecteur.detect(image).detections.map(d => {
      const c = d.categories[0], b = d.boundingBox;
      return {nom: FR[c.categoryName] || c.categoryName || 'objet', score: c.score, x: b.originX, y: b.originY, w: b.width, h: b.height};
    });
    etat.style.display = 'none'; canvas.style.display = 'block';
    dessiner();
  } catch (e) {
    erreur('La reconnaissance n’a pas pu démarrer. Mettez à jour « Android System WebView » puis réessayez. Détail : ' + String(e && e.message || e).slice(0, 200));
  }
}
demarrer();
