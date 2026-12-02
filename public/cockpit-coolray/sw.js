const C = 'cockpit-v4';
const F = ['./', './index.html', './manifest.json', './dictionnaire_menus.json'];

self.addEventListener('install', (e) => {
  e.waitUntil(
    caches
      .open(C)
      .then((c) => c.addAll(F))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches
      .keys()
      .then((keys) => Promise.all(keys.filter((x) => x.startsWith('cockpit-') && x !== C).map((x) => caches.delete(x))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET') return;
  const url = new URL(e.request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith('/api/')) return;
  e.respondWith(
    fetch(e.request)
      .then((r) => {
        if (r && r.ok) {
          const cp = r.clone();
          caches.open(C).then((c) => c.put(e.request, cp));
        }
        return r;
      })
      .catch(() => caches.match(e.request).then((m) => m || caches.match('./index.html')))
  );
});
