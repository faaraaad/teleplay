// App-shell cache so the PWA opens offline; Telegram traffic is a WebSocket and never hits this.
const C = "teleplay-v4", F = ["./", "style.css", "tg.js", "icons.js", "store.js", "tele.js", "player.js", "ui.js", "manifest.webmanifest", "icon.svg", "icon-192.png", "vazirmatn_regular.ttf", "vazirmatn_bold.ttf"];
self.addEventListener("install", (e) => e.waitUntil(caches.open(C).then((c) => c.addAll(F)).then(() => self.skipWaiting())));
self.addEventListener("activate", (e) => e.waitUntil(caches.keys().then((k) => Promise.all(k.filter((x) => x !== C).map((x) => caches.delete(x)))).then(() => clients.claim())));
// network first so updates arrive at once; the cache only answers when offline
self.addEventListener("fetch", (e) => { if (e.request.method !== "GET") return; e.respondWith(fetch(e.request).then((r) => { const c = r.clone(); caches.open(C).then((x) => x.put(e.request, c)); return r; }).catch(() => caches.match(e.request))); });
