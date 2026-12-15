"use client";

import { useEffect, useState } from "react";

const INTRO_SESSION_KEY = "urainada_intro_seen_v2";

/**
 * 1.9s (0.4x Slow-Mo) Kinetic SVG Micro-Signature Intro for UraiNada:
 * - Renders nothing during SSR (0 SEO/LCP penalty).
 * - Plays once per browser tab session (never interrupts F5 while editing).
 * - Draws the exact permanent D1 logo strokes (U white -> n gold) via pure CSS.
 * - Pointer-events disabled throughout so the app underneath stays immediately reachable.
 */
export default function BrandMicroIntro() {
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    if (typeof window === "undefined") return;
    if (window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return;

    try {
      if (window.sessionStorage.getItem(INTRO_SESSION_KEY) === "1") return;
      window.sessionStorage.setItem(INTRO_SESSION_KEY, "1");
    } catch {
      // Ignore restricted storage environments and play once cleanly
    }

    setVisible(true);
    const timer = window.setTimeout(() => {
      setVisible(false);
    }, 1980);

    return () => window.clearTimeout(timer);
  }, []);

  if (!visible) return null;

  return (
    <div
      aria-hidden="true"
      className="urainada-intro-curtain pointer-events-none fixed inset-0 z-[70] flex flex-col items-center justify-center gap-3"
      style={{
        backgroundColor: "var(--bg-app)",
        color: "var(--text-main)",
      }}
    >
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 32 32"
        fill="none"
        className="urainada-intro-box h-16 w-16"
        aria-hidden="true"
      >
        <rect width="32" height="32" rx="8" fill="#18181B" />
        <rect
          x="0.5"
          y="0.5"
          width="31"
          height="31"
          rx="7.5"
          stroke="rgba(255,255,255,0.14)"
          strokeWidth="1"
        />
        <path
          className="urainada-intro-path-u"
          d="M 6 9.5 V 17.5 C 6 22.8 9.2 24.5 11.6 24.5 C 14.1 24.5 15.2 22.2 15.6 18.2"
          stroke="#FFFFFF"
          strokeWidth="2.8"
          strokeLinecap="round"
        />
        <path
          className="urainada-intro-path-n"
          d="M 16.4 13.8 C 16.8 9.8 17.9 7.5 20.4 7.5 C 22.8 7.5 26 9.2 26 14.5 V 22.5"
          stroke="#F59E0B"
          strokeWidth="2.8"
          strokeLinecap="round"
        />
      </svg>
      <span className="urainada-intro-wordmark text-base font-extrabold tracking-tight">
        UraiNada
      </span>
    </div>
  );
}
