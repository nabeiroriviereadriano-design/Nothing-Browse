'use strict';
// Relais entre le détecteur (background) et l'application, pour la page principale.
(function () {
  if (window.top !== window) return;
  const sent = new Set();

  function send(item) {
    if (!item || !item.url || sent.has(item.url)) return;
    sent.add(item.url);
    item.pageUrl = location.href;
    browser.runtime.sendNativeMessage('browser', item).catch(() => {});
  }

  browser.runtime.onMessage.addListener((msg) => {
    if (msg && msg.type === 'media') send(msg);
  });

  browser.runtime.sendMessage({ type: 'hello' })
    .then((res) => {
      if (!res) return;
      // Conteneur de cookies de l'onglet (espace secret) : utile pour yt-dlp.
      if (res.storeId) browser.runtime.sendNativeMessage('browser', { type: 'context', storeId: res.storeId }).catch(() => {});
      (res.items || []).forEach(send);
    })
    .catch(() => {});

  // Vidéos directes dans la page (src http/https ; les « blob: » sont repérés côté réseau).
  function scan() {
    document.querySelectorAll('video, video > source').forEach((v) => {
      const src = v.currentSrc || v.src;
      if (!src || !/^https?:/i.test(src)) return;
      send({
        type: 'media',
        kind: /\.m3u8(\?|#|$)/i.test(src) ? 'hls' : (/\.mpd(\?|#|$)/i.test(src) ? 'dash' : 'file'),
        url: src.split('#')[0], mime: '', size: 0, frameUrl: location.href, ts: Date.now(),
      });
    });
  }
  document.addEventListener('play', scan, true);
  document.addEventListener('loadedmetadata', scan, true);
  window.addEventListener('load', () => setTimeout(scan, 800));

  // Navigation interne (sites « single page ») : on repart de zéro.
  let last = location.origin + location.pathname;
  setInterval(() => {
    const now = location.origin + location.pathname;
    if (now !== last) {
      last = now;
      sent.clear();
      browser.runtime.sendNativeMessage('browser', { type: 'navigated', url: location.href }).catch(() => {});
    }
  }, 1000);
})();
