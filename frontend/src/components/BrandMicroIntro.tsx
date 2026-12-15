"use client";

import { useEffect, useLayoutEffect, useState } from "react";

const INTRO_SESSION_KEY = "urainada_intro_seen_v3";
const useIsomorphicLayoutEffect =
  typeof window !== "undefined" ? useLayoutEffect : useEffect;

/**
 * 1.9s (0.4x Slow-Mo) Kinetic SVG Micro-Signature Intro for UraiNada:
 * - Coordinated with <head> pre-paint data-intro-pending so the main page never flashes before intro.
 * - Renders nothing during SSR (0 SEO penalty; Googlebot reads full DOM).
 * - Plays once per browser tab session (never interrupts F5 while editing).
 * - Draws the exact permanent D1 logo strokes (U white -> n gold) via pure CSS.
 * - Pointer-events disabled throughout so the app underneath stays immediately reachable.
 */
export default function BrandMicroIntro() {
  const [visible, setVisible] = useState(false);

  useIsomorphicLayoutEffect(() => {
    if (typeof window === "undefined") return;
    const root = document.documentElement;

    if (window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) {
      root.removeAttribute("data-intro-pending");
      return;
    }

    try {
      if (window.sessionStorage.getItem(INTRO_SESSION_KEY) === "1") {
        root.removeAttribute("data-intro-pending");
        return;
      }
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

  useIsomorphicLayoutEffect(() => {
    if (visible && typeof document !== "undefined") {
      document.documentElement.removeAttribute("data-intro-pending");
    }
  }, [visible]);

  if (!visible) return null;

  return (
    <div
      data-urainada-intro="1"
      aria-hidden="true"
      className="urainada-intro-curtain pointer-events-none fixed inset-0 z-[70]"
      style={{
        backgroundColor: "var(--bg-app)",
        color: "var(--text-main)",
      }}
    >
      {/* Lock centered stage to constant 100svh so mobile address/nav bar insets never nudge the logo upward */}
      <div className="flex h-[100svh] w-full flex-col items-center justify-center gap-3">
        <svg
          xmlns="http://www.w3.org/2000/svg"
          viewBox="0 0 32 32"
          fill="none"
          className="urainada-intro-box h-16 w-16 shrink-0"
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
        <span className="urainada-intro-wordmark h-5 text-base font-extrabold leading-none tracking-tight">
          UraiNada
        </span>
      </div>
    </div>
  );
}
