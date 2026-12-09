'use strict';
// Repère les flux vidéo chargés par chaque onglet et les transmet à l'application
// via le script de contenu de l'onglet (qui connaît sa GeckoSession).

const store = new Map(); // tabId -> Map(url -> item)

const HLS = /\.m3u8(\?|#|$)/i;
const DASH = /\.mpd(\?|#|$)/i;
const VIDEO_EXT = /\.(mp4|m4v|webm|mkv|mov|flv|3gp|ogv|avi|wmv)(\?|#|$)/i;
const SEGMENT = /\.(ts|m4s|m4a|aac|mp3|opus|vtt|webvtt|srt|key|cmfv|cmfa|jpg|jpeg|png|gif|webp|js|css)(\?|#|$)/i;
const IGNORED_HOSTS = /(^|\.)(googlevideo\.com|doubleclick\.net|googlesyndication\.com|googleadservices\.com|ytimg\.com)$/i;
const MIN_FILE = 300 * 1024;

function header(headers, name) {
  name = name.toLowerCase();
  for (const h of headers || []) if (h.name.toLowerCase() === name) return h.value || '';
  return '';
}

function totalSize(headers) {
  const m = /\/(\d+)\s*$/.exec(header(headers, 'content-range'));
  if (m) return Number(m[1]);
  const n = parseInt(header(headers, 'content-length'), 10);
  return isNaN(n) ? 0 : n;
}

function classify(url, contentType, size) {
  const ct = (contentType || '').toLowerCase().split(';')[0].trim();
  if (ct.includes('mpegurl') || HLS.test(url)) return 'hls';
  if (ct === 'application/dash+xml' || DASH.test(url)) return 'dash';
  if (ct === 'video/mp2t' || ct === 'video/iso.segment' || ct.startsWith('audio/') ||
      ct.startsWith('image/') || ct.startsWith('text/')) return null;
  if (SEGMENT.test(url)) return null;
  const generic = ct === '' || ct === 'application/octet-stream' || ct === 'binary/octet-stream';
  const video = ct.startsWith('video/') || (generic && VIDEO_EXT.test(url));
  if (!video) return null;
  if (size && size < MIN_FILE) return null;
  return 'file';
}

function hostOf(u) { try { return new URL(u).hostname; } catch (e) { return ''; } }

browser.webRequest.onBeforeRequest.addListener((d) => {
  if (d.type === 'main_frame') store.delete(d.tabId);
}, { urls: ['<all_urls>'], types: ['main_frame'] });

browser.webRequest.onHeadersReceived.addListener((d) => {
  if (d.tabId < 0 || d.statusCode >= 400) return;
  if (IGNORED_HOSTS.test(hostOf(d.url))) return;
  const size = totalSize(d.responseHeaders);
  const kind = classify(d.url, header(d.responseHeaders, 'content-type'), size);
  if (!kind) return;
  let items = store.get(d.tabId);
  if (!items) { items = new Map(); store.set(d.tabId, items); }
  const url = d.url.split('#')[0];
  if (items.has(url) || items.size >= 60) return;
  const item = {
    type: 'media', kind, url,
    mime: header(d.responseHeaders, 'content-type'),
    size,
    frameUrl: d.documentUrl || d.originUrl || '',
    ts: Date.now(),
  };
  items.set(url, item);
  browser.tabs.sendMessage(d.tabId, item, { frameId: 0 }).catch(() => {});
}, { urls: ['<all_urls>'], types: ['media', 'xmlhttprequest', 'object', 'other'] }, ['responseHeaders']);

browser.tabs.onRemoved.addListener((tabId) => store.delete(tabId));

// Le script de contenu récupère ce qui a été vu avant son chargement.
browser.runtime.onMessage.addListener((msg, sender) => {
  if (msg && msg.type === 'hello' && sender.tab) {
    const items = store.get(sender.tab.id);
    return Promise.resolve({
      items: items ? [...items.values()] : [],
      storeId: sender.tab.cookieStoreId || null,
    });
  }
  return undefined;
});

// ---- Canal avec l'application : cookies du navigateur pour yt-dlp ----
let port = null;

function connect() {
  try {
    port = browser.runtime.connectNative('browser');
    port.onMessage.addListener(onAppMessage);
    port.onDisconnect.addListener(() => { port = null; setTimeout(connect, 1500); });
  } catch (e) {
    setTimeout(connect, 3000);
  }
}

async function cookiesFor(url, storeId) {
  try { return await browser.cookies.getAll({ url, storeId, partitionKey: {} }); }
  catch (e) {
    try { return await browser.cookies.getAll({ url, storeId }); } catch (e2) { return []; }
  }
}

async function onAppMessage(msg) {
  if (!msg || msg.type !== 'cookies') return;
  const out = [];
  const seen = new Set();
  try {
    let storeId = msg.storeId || undefined;
    if (!storeId && msg.private) {
      const stores = await browser.cookies.getAllCookieStores();
      const p = stores.find((s) => s.incognito);
      storeId = p ? p.id : undefined;
    }
    for (const url of msg.urls || []) {
      for (const c of await cookiesFor(url, storeId)) {
        const key = c.domain + '|' + c.path + '|' + c.name;
        if (seen.has(key)) continue;
        seen.add(key);
        out.push({
          domain: c.domain, hostOnly: !!c.hostOnly, path: c.path || '/',
          secure: !!c.secure, expirationDate: c.expirationDate || 0,
          name: c.name, value: c.value,
        });
      }
    }
  } catch (e) { /* cookies indisponibles : téléchargement sans */ }
  if (port) port.postMessage({ type: 'cookies', id: msg.id, cookies: out });
}

connect();
