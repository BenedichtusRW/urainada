/* UraiNada Lightweight Offline PWA Shell Service Worker
 * - Network-First for HTML/RSC navigations (zero stale deploys when online, offline fallback to cached shell)
 * - Cache-First with bounded eviction for content-hashed /_next/static/* assets
 * - Never intercepts /api/*, POST requests, or external origins (Modal Cloud, HuggingFace ONNX, jsDelivr)
 */

const SHELL_CACHE = "urainada-shell-v1";
const STATIC_CACHE = "urainada-static-v1";
const MAX_STATIC_ENTRIES = 80;

const PRECACHE_URLS = [
  "/",
  "/manifest.webmanifest",
  "/favicon.ico",
  "/icon-48.png",
  "/icon-192.png",
  "/apple-touch-icon.png",
];

self.addEventListener("install", (event) => {
  self.skipWaiting();
  event.waitUntil(
    caches
      .open(SHELL_CACHE)
      .then((cache) =>
        Promise.allSettled(
          PRECACHE_URLS.map((u) =>
            fetch(u, { cache: "reload" }).then((res) => {
              if (res.ok) return cache.put(u, res);
            })
          )
        )
      )
      .catch(() => undefined)
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((keys) =>
        Promise.all(
          keys
            .filter((k) => k !== SHELL_CACHE && k !== STATIC_CACHE)
            .map((k) => caches.delete(k))
        )
      )
      .then(() => self.clients.claim())
  );
});

async function trimCache(cacheName, maxEntries) {
  try {
    const cache = await caches.open(cacheName);
    const keys = await cache.keys();
    if (keys.length <= maxEntries) return;
    const excess = keys.length - maxEntries;
    for (let i = 0; i < excess; i++) {
      await cache.delete(keys[i]);
    }
  } catch {
    // ignore
  }
}

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return;

  let url;
  try {
    url = new URL(req.url);
  } catch {
    return;
  }

  // Only handle same-origin requests; leave Modal, HuggingFace, jsDelivr untouched
  if (url.origin !== self.location.origin) return;

  // Never cache API endpoints, Next HMR, or SW itself
  if (
    url.pathname.startsWith("/api/") ||
    url.pathname.startsWith("/_next/webpack-hmr") ||
    url.pathname === "/sw.js"
  ) {
    return;
  }

  // 1) Content-hashed Next.js static bundles (/_next/static/*): Cache-First
  if (url.pathname.startsWith("/_next/static/")) {
    event.respondWith(
      caches.open(STATIC_CACHE).then(async (cache) => {
        const hit = await cache.match(req);
        if (hit) return hit;
        const res = await fetch(req);
        if (res && res.status === 200) {
          cache.put(req, res.clone());
          void trimCache(STATIC_CACHE, MAX_STATIC_ENTRIES);
        }
        return res;
      })
    );
    return;
  }

  // 2) Icons & webmanifest: Stale-While-Revalidate
  if (
    url.pathname === "/manifest.webmanifest" ||
    url.pathname === "/favicon.ico" ||
    url.pathname.startsWith("/icon-") ||
    url.pathname === "/apple-touch-icon.png"
  ) {
    event.respondWith(
      caches.open(SHELL_CACHE).then(async (cache) => {
        const cached = await cache.match(req);
        const networkPromise = fetch(req)
          .then((res) => {
            if (res && res.status === 200) {
              cache.put(req, res.clone());
            }
            return res;
          })
          .catch(() => null);
        return cached || (await networkPromise) || Response.error();
      })
    );
    return;
  }

  // 3) HTML document navigations: Network-First -> offline fallback to cached page or "/" shell
  const accept = req.headers.get("accept") || "";
  if (req.mode === "navigate" || accept.includes("text/html")) {
    event.respondWith(
      (async () => {
        const cache = await caches.open(SHELL_CACHE);
        try {
          const fresh = await fetch(req);
          if (fresh && fresh.status === 200) {
            cache.put(req, fresh.clone());
          }
          return fresh;
        } catch {
          const exact = await cache.match(req);
          if (exact) return exact;
          const rootShell = await cache.match("/");
          if (rootShell) return rootShell;
          throw new Error("Offline");
        }
      })()
    );
  }
});
