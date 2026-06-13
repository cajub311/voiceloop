/* VoiceLoop service worker — offline shell, install, share-target, notifications.
 *
 * Note on background limits: a service worker can cache, receive Push, and show
 * notifications, but it CANNOT run the microphone, SpeechRecognition, or TTS in
 * the background. True "read/send SMS while the phone is closed" needs the native
 * Capacitor wrapper (see native/README-ANDROID.md). This SW makes the PWA
 * installable, offline-capable, and able to receive shared text + push pings.
 */
const CACHE = 'voiceloop-v1';
const SHELL = [
  './',
  './index.html',
  './manifest.webmanifest',
  './icons/icon.svg',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/icon-maskable-512.png'
];

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener('activate', (e) => {
  e.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim())
  );
});

// Network-first for navigations (so share-target query params + fresh app load
// always reach the page), falling back to cached shell when offline.
// Cache-first for static assets.
self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);

  if (req.mode === 'navigate') {
    e.respondWith(
      fetch(req).catch(() => caches.match('./index.html').then((r) => r || caches.match('./')))
    );
    return;
  }

  if (url.origin === self.location.origin) {
    e.respondWith(
      caches.match(req).then((hit) => hit || fetch(req).then((res) => {
        const copy = res.clone();
        caches.open(CACHE).then((c) => c.put(req, copy)).catch(() => {});
        return res;
      }).catch(() => hit))
    );
  }
});

// Push notification -> ping the user (e.g. "new message", reminders).
self.addEventListener('push', (e) => {
  let data = { title: 'VoiceLoop', body: 'You have a new message.' };
  try { if (e.data) data = Object.assign(data, e.data.json()); } catch (_) {}
  e.waitUntil(self.registration.showNotification(data.title, {
    body: data.body,
    icon: 'icons/icon-192.png',
    badge: 'icons/icon-192.png',
    tag: data.tag || 'voiceloop',
    data: data
  }));
});

// Focus or open the app when a notification is tapped, and tell the page to
// read the message aloud.
self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  const payload = e.notification.data || {};
  e.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const c of all) {
      if ('focus' in c) { c.focus(); c.postMessage({ type: 'notification', payload }); return; }
    }
    await self.clients.openWindow('./?action=listen');
  })());
});
