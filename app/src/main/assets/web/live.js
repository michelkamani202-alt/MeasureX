import {FilesetResolver, ObjectDetector} from './vision_bundle.mjs';
import {FR} from './fr.js';

const video = document.getElementById('video');
const calque = document.getElementById('calque');
const etat = document.getElementById('etat');
const pont = window.Android;
const params = new URLSearchParams(location.search);
let min = parseFloat(params.get('min')) || 0.5;
let pause = false, vus = [], dernier = -1, envoi = 0, flux = null;

function erreur(message) { etat.style.display = 'block'; etat.textContent = message; pont.onError(message); }

function boites(g, liste, largeur, hauteur) {
  const t = Math.max(14, Math.round(Math.max(largeur, hauteur) / 38));
  g.lineWidth = Math.max(2, t / 5); g.font = 'bold ' + t + 'px sans-serif'; g.textBaseline = 'top';
  for (const d of liste) {
    g.strokeStyle = '#39E75F'; g.strokeRect(d.x, d.y, d.w, d.h);
    const s = d.nom + ' ' + Math.round(d.score * 100) + ' %';
    const w = g.measureText(s).width + 8;
    const x = Math.max(0, Math.min(d.x, largeur - w)), y = Math.max(0, d.y - t - 6);
    g.fillStyle = '#39E75F'; g.fillRect(x, y, w, t + 6);
    g.fillStyle = '#06230D'; g.fillText(s, x + 4, y + 3);
  }
}

function dessiner() {
  if (calque.width !== video.videoWidth) { calque.width = video.videoWidth; calque.height = video.videoHeight; }
  const g = calque.getContext('2d');
  g.clearRect(0, 0, calque.width, calque.height);
  boites(g, vus.filter(d => d.score >= min), calque.width, calque.height);
}

function signaler() {
  pont.onResult(JSON.stringify(vus.filter(d => d.score >= min).map(d => ({nom: d.nom, score: d.score}))));
}

window.setMin = v => { min = v; if (video.videoWidth) { dessiner(); signaler(); } };
window.setPause = v => { pause = v; if (v) video.pause(); else video.play(); };
window.arreter = () => { pause = true; if (flux) flux.getTracks().forEach(p => p.stop()); flux = null; };
window.capturer = () => {
  if (!video.videoWidth) return;
  const c = document.createElement('canvas');
  c.width = video.videoWidth; c.height = video.videoHeight;
  const g = c.getContext('2d');
  g.drawImage(video, 0, 0);
  const brute = c.toDataURL('image/jpeg', 0.92);
  boites(g, vus.filter(d => d.score >= min), c.width, c.height);
  pont.onCapture(c.toDataURL('image/jpeg', 0.9), brute);
};

async function demarrer() {
  try {
    flux = await navigator.mediaDevices.getUserMedia(
      {audio: false, video: {facingMode: params.get('face') || 'environment', width: {ideal: 1280}, height: {ideal: 720}}});
  } catch (e) {
    erreur(e && e.name === 'NotAllowedError' ? 'La caméra n’est pas autorisée. Autorisez-la dans les réglages de l’application.' : 'La caméra n’a pas pu s’ouvrir (' + (e && e.name || e) + '). Fermez les autres applications qui l’utilisent.');
    return;
  }
  try {
    video.srcObject = flux;
    await video.play();
    const fichiers = await FilesetResolver.forVisionTasks('./wasm');
    const detecteur = await ObjectDetector.createFromOptions(fichiers,
      {baseOptions: {modelAssetPath: 'objets.tflite'}, runningMode: 'VIDEO', scoreThreshold: 0.3, maxResults: 15});
    etat.style.display = 'none';
    const boucle = () => {
      if (!flux) return;
      if (!pause && video.readyState >= 2 && video.currentTime !== dernier) {
        dernier = video.currentTime;
        const t = performance.now();
        try {
          vus = detecteur.detectForVideo(video, t).detections.map(d => {
            const c = d.categories[0], b = d.boundingBox;
            return {nom: FR[c.categoryName] || c.categoryName || 'objet', score: c.score, x: b.originX, y: b.originY, w: b.width, h: b.height};
          });
        } catch (e) { erreur('L’analyse en direct s’est arrêtée : ' + String(e && e.message || e).slice(0, 160)); return; }
        dessiner();
        if (t - envoi > 300) { envoi = t; signaler(); }
      }
      setTimeout(() => requestAnimationFrame(boucle), 40);
    };
    boucle();
  } catch (e) {
    erreur('La reconnaissance n’a pas pu démarrer. Mettez à jour « Android System WebView » puis réessayez. Détail : ' + String(e && e.message || e).slice(0, 200));
  }
}
demarrer();
