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

  // ---- Vidéo en lecture (format de la fenêtre « image dans l'image ») ----
  let port = null;
  try {
    port = browser.runtime.connectNative('browser');
    port.onMessage.addListener(onAppMessage);
    port.onDisconnect.addListener(() => { port = null; });
  } catch (e) { port = null; }

  function post(msg) {
    if (port) { try { port.postMessage(msg); return; } catch (e) { /* canal fermé */ } }
    browser.runtime.sendNativeMessage('browser', msg).catch(() => {});
  }

  function playingVideo() {
    let best = null; let area = 0;
    document.querySelectorAll('video').forEach((v) => {
      if (v.paused || v.ended || !v.videoWidth) return;
      const r = v.getBoundingClientRect();
      const a = Math.max(1, r.width * r.height);
      if (a > area) { area = a; best = v; }
    });
    return best;
  }

  let lastVideo = '';
  function reportVideo() {
    const v = playingVideo();
    const msg = v ? { type: 'video', playing: true, w: v.videoWidth, h: v.videoHeight } : { type: 'video', playing: false };
    const key = JSON.stringify(msg);
    if (key === lastVideo) return;
    lastVideo = key;
    post(msg);
  }
  ['playing', 'pause', 'ended', 'emptied', 'loadedmetadata'].forEach((ev) =>
    document.addEventListener(ev, () => setTimeout(reportVideo, 50), true));

  // ---- Image dans l'image : la vidéo occupe toute la fenêtre, le reste est masqué ----
  let pip = null;
  function pipTarget() {
    const v = playingVideo();
    if (v) return v;
    let best = null; let area = 0;
    document.querySelectorAll('video, iframe').forEach((el) => {
      const r = el.getBoundingClientRect();
      const a = r.width * r.height;
      if (a > area && r.width > 120 && r.height > 80) { area = a; best = el; }
    });
    return best;
  }
  function saveStyle(el, css) {
    pip.saved.push([el, el.getAttribute('style')]);
    el.setAttribute('style', (el.getAttribute('style') || '') + ';' + css);
  }
  function enterPip() {
    if (pip) return;
    const target = pipTarget();
    if (!target) return;
    pip = { saved: [] };
    for (let a = target.parentElement; a && a !== document.documentElement; a = a.parentElement) {
      const cs = getComputedStyle(a);
      if (cs.transform !== 'none' || cs.filter !== 'none' || cs.perspective !== 'none' ||
          (cs.contain && cs.contain !== 'none') || (cs.willChange && cs.willChange !== 'auto') ||
          (cs.clipPath && cs.clipPath !== 'none') || (cs.mask && cs.mask !== 'none' && cs.mask !== '')) {
        saveStyle(a, 'transform:none!important;filter:none!important;perspective:none!important;contain:none!important;' +
          'will-change:auto!important;clip-path:none!important;mask:none!important');
      }
    }
    saveStyle(document.documentElement, 'background:#000!important;overflow:hidden!important');
    if (document.body) saveStyle(document.body, 'visibility:hidden!important;overflow:hidden!important');
    saveStyle(target, 'visibility:visible!important;position:fixed!important;left:0!important;top:0!important;' +
      'right:auto!important;bottom:auto!important;width:100vw!important;height:100vh!important;max-width:none!important;' +
      'max-height:none!important;min-width:0!important;min-height:0!important;margin:0!important;padding:0!important;' +
      'border:0!important;transform:none!important;object-fit:contain!important;background:#000!important;' +
      'z-index:2147483647!important;opacity:1!important');
  }
  function exitPip() {
    if (!pip) return;
    for (let i = pip.saved.length - 1; i >= 0; i--) {
      const [el, style] = pip.saved[i];
      if (style === null) el.removeAttribute('style'); else el.setAttribute('style', style);
    }
    pip = null;
  }
  function onAppMessage(msg) {
    if (!msg) return;
    if (msg.type === 'pip') { if (msg.on) enterPip(); else exitPip(); }
    if (msg.type === 'probe') {
      const v = playingVideo() || document.querySelector('video');
      post({ type: 'probe', t: v ? v.currentTime : -1, paused: v ? v.paused : true, hidden: document.hidden });
    }
  }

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
