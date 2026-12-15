"use client";

import { useEffect } from "react";

/**
 * Registers the network-first offline PWA Service Worker in production only,
 * and gently pre-warms the lazy PlaylistEffectsPlayer chunk during idle time
 * so installed mobile PWAs can open Mudah, Studio, and Playlist even offline.
 */
export default function PwaServiceWorkerRegister() {
  useEffect(() => {
    if (typeof window === "undefined") return;
    if (process.env.NODE_ENV !== "production") return;

    if ("serviceWorker" in navigator) {
      const register = () => {
        navigator.serviceWorker
          .register("/sw.js", { scope: "/", updateViaCache: "none" })
          .catch(() => {
            // Ignore restricted private browsing / WebView environments
          });
      };

      if (document.readyState === "complete") {
        register();
      } else {
        window.addEventListener("load", register, { once: true });
      }
    }

    // Idle background warm-up (skipped when Data Saver is active) so offline Playlist works seamlessly
    const conn = (
      navigator as Navigator & { connection?: { saveData?: boolean } }
    ).connection;
    if (!conn?.saveData) {
      const timer = window.setTimeout(() => {
        void import("@/components/PlaylistEffectsPlayer").catch(() => undefined);
      }, 3800);
      return () => window.clearTimeout(timer);
    }
  }, []);

  return null;
}
