"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import type { TrackCutRegion } from "@/lib/audioEngine";

const MIN_TRIM_GAP = 0.5;

interface TrimRangeBarProps {
  peaks: number[];
  duration: number;
  currentTime: number;
  trimStart: number;
  trimEnd: number;
  theme: "light" | "dark";
  palette?: "indigo" | "teal" | "gold";
  accentColor?: string;
  cutRegions?: TrackCutRegion[];
  onSeek: (time: number) => void;
  onTrimStartChange: (time: number) => void;
  onTrimEndChange: (time: number) => void;
}

export default function TrimRangeBar({
  peaks,
  duration,
  currentTime,
  trimStart,
  trimEnd,
  theme,
  palette = "indigo",
  accentColor,
  cutRegions = [],
  onSeek,
  onTrimStartChange,
  onTrimEndChange,
}: TrimRangeBarProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [activeDrag, setActiveDrag] = useState<"none" | "seek" | "start" | "end">("none");

  const draw = useCallback(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    const width = Math.max(120, Math.floor(rect.width));
    const height = Math.max(48, Math.floor(rect.height));

    if (canvas.width !== width * dpr || canvas.height !== height * dpr) {
      canvas.width = width * dpr;
      canvas.height = height * dpr;
    }

    const isLight = theme === "light";
    const rootStyle = getComputedStyle(document.documentElement);
    const accentHex = accentColor || rootStyle.getPropertyValue("--accent").trim() || "#d97706";
    const accentSoft = accentColor
      ? `${accentColor}1c`
      : rootStyle.getPropertyValue("--accent-soft").trim() || "rgba(217, 119, 6, 0.14)";
    const dangerHex = rootStyle.getPropertyValue("--danger").trim() || "#f87171";
    ctx.save();
    ctx.scale(dpr, dpr);
    ctx.clearRect(0, 0, width, height);

    const midY = height / 2;
    const sx = duration > 0 ? (trimStart / duration) * width : 0;
    const ex = duration > 0 ? (trimEnd / duration) * width : width;

    // Waveform bars
    const count = peaks.length;
    if (count > 0) {
      const targetBars = Math.max(64, Math.min(count, Math.floor(width / 2.6)));
      const step = width / targetBars;
      const barW = Math.max(1.2, step - 1);
      const maxAmp = (height / 2) * 0.78;

      for (let i = 0; i < targetBars; i++) {
        const pStart = Math.floor((i * count) / targetBars);
        const pEnd = Math.max(pStart + 1, Math.floor(((i + 1) * count) / targetBars));
        let peakVal = 0;
        for (let p = pStart; p < pEnd && p < count; p++) {
          if (peaks[p] > peakVal) peakVal = peaks[p];
        }
        const x = i * step;
        const barTime = duration > 0 ? ((x + barW * 0.5) / width) * duration : 0;
        const inCut = cutRegions.some((c) => barTime >= c.start && barTime <= c.end);
        const inRange = x + barW >= sx && x <= ex && !inCut;
        const amp = Math.max(1.5, peakVal * maxAmp * (inCut ? 0.35 : 1));
        if (inRange) {
          ctx.fillStyle = accentHex;
        } else {
          ctx.fillStyle = isLight ? "rgba(15, 23, 42, 0.18)" : "rgba(255, 255, 255, 0.18)";
        }
        ctx.beginPath();
        ctx.roundRect(x, midY - amp, barW, amp * 2, 1);
        ctx.fill();
      }
    }

    // Dim outside A-B
    ctx.fillStyle = isLight ? "rgba(15, 23, 42, 0.12)" : "rgba(0, 0, 0, 0.48)";
    if (sx > 0) ctx.fillRect(0, 0, sx, height);
    if (ex < width) ctx.fillRect(ex, 0, width - ex, height);

    // Highlight border rails for kept region
    ctx.fillStyle = accentSoft;
    ctx.fillRect(sx, 0, Math.max(2, ex - sx), height);
    ctx.fillStyle = accentHex;
    ctx.fillRect(sx, 0, Math.max(2, ex - sx), 2);
    ctx.fillRect(sx, height - 2, Math.max(2, ex - sx), 2);

    // Middle cut-out regions
    if (cutRegions.length > 0 && duration > 0) {
      for (const cut of cutRegions) {
        const cx1 = (Math.max(0, cut.start) / duration) * width;
        const cx2 = (Math.min(duration, cut.end) / duration) * width;
        ctx.fillStyle = isLight ? "rgba(220, 38, 38, 0.16)" : "rgba(248, 113, 113, 0.22)";
        ctx.fillRect(cx1, 0, Math.max(2, cx2 - cx1), height);
        ctx.strokeStyle = dangerHex;
        ctx.lineWidth = 1.5;
        ctx.beginPath();
        ctx.moveTo(cx1, 0);
        ctx.lineTo(cx1, height);
        ctx.moveTo(cx2, 0);
        ctx.lineTo(cx2, height);
        ctx.stroke();
      }
    }

    // Live Playhead
    if (duration > 0) {
      const px = Math.max(0, Math.min(width, (currentTime / duration) * width));
      ctx.strokeStyle = isLight ? "#0f172a" : "#f8fafc";
      ctx.lineWidth = 1.75;
      ctx.beginPath();
      ctx.moveTo(px, 0);
      ctx.lineTo(px, height);
      ctx.stroke();
    }

    ctx.restore();
  }, [peaks, duration, currentTime, trimStart, trimEnd, theme, palette, accentColor, cutRegions]);

  useEffect(() => {
    draw();
  }, [draw]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(() => draw());
    observer.observe(canvas);
    return () => observer.disconnect();
  }, [draw]);

  const timeFromClientX = (clientX: number): number | null => {
    const box = containerRef.current;
    if (!box || duration <= 0) return null;
    const rect = box.getBoundingClientRect();
    if (rect.width <= 0) return null;
    const ratio = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    return ratio * duration;
  };

  const applyDrag = (mode: "seek" | "start" | "end", clientX: number) => {
    const t = timeFromClientX(clientX);
    if (t === null) return;
    if (mode === "start") {
      onTrimStartChange(Math.max(0, Math.min(trimEnd - MIN_TRIM_GAP, t)));
    } else if (mode === "end") {
      onTrimEndChange(Math.min(duration, Math.max(trimStart + MIN_TRIM_GAP, t)));
    } else {
      onSeek(t);
    }
  };

  const startPct = duration > 0 ? Math.max(0, Math.min(100, (trimStart / duration) * 100)) : 0;
  const endPct = duration > 0 ? Math.max(0, Math.min(100, (trimEnd / duration) * 100)) : 100;

  return (
    <div className="space-y-1.5">
      <div
        ref={containerRef}
        onPointerDown={(e) => {
          if (duration <= 0) return;
          const box = containerRef.current;
          if (!box) return;
          const rect = box.getBoundingClientRect();
          const localX = e.clientX - rect.left;
          const sx = (trimStart / duration) * rect.width;
          const ex = (trimEnd / duration) * rect.width;
          const hitRadius = e.pointerType === "touch" ? 24 : 14;
          const hitA = Math.abs(localX - sx) <= hitRadius || (localX >= sx - 4 && localX <= sx + 24);
          const hitB = Math.abs(localX - ex) <= hitRadius || (localX >= ex - 24 && localX <= ex + 4);

          let mode: "seek" | "start" | "end" = "seek";
          if (hitA || hitB) {
            if (hitA && hitB) {
              mode = Math.abs(localX - sx) <= Math.abs(localX - ex) ? "start" : "end";
            } else {
              mode = hitA ? "start" : "end";
            }
          }

          e.preventDefault();
          setActiveDrag(mode);
          try {
            e.currentTarget.setPointerCapture(e.pointerId);
          } catch {
            // ignore
          }
          applyDrag(mode, e.clientX);
        }}
        onPointerMove={(e) => {
          if (activeDrag === "none") return;
          e.preventDefault();
          applyDrag(activeDrag, e.clientX);
        }}
        onPointerUp={() => setActiveDrag("none")}
        onPointerCancel={() => setActiveDrag("none")}
        className="relative h-16 w-full touch-none select-none overflow-hidden rounded-xl border"
        style={{
          backgroundColor: "var(--bg-canvas)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <canvas ref={canvasRef} className="block h-full w-full cursor-pointer" />

        {/* Tactile Handle A (Left Edge) */}
        <div
          aria-label="Geser Titik Mulai A"
          className="pointer-events-none absolute inset-y-0 z-10 flex items-start"
          style={{ left: `${startPct}%` }}
        >
          <div className="h-full w-0.5" style={{ backgroundColor: accentColor || "var(--accent)" }} />
          <span
            className="-ml-[1px] mt-0.5 inline-flex h-5 w-5 items-center justify-center rounded-r-md font-mono text-[10px] font-extrabold text-white shadow-sm"
            style={{
              backgroundColor: accentColor || "var(--accent)",
              transform: activeDrag === "start" ? "scale(1.12)" : "scale(1)",
            }}
          >
            A
          </span>
        </div>

        {/* Tactile Handle B (Right Edge) */}
        <div
          aria-label="Geser Titik Selesai B"
          className="pointer-events-none absolute inset-y-0 z-10 flex items-start"
          style={{ left: `${endPct}%`, transform: "translateX(-100%)" }}
        >
          <span
            className="-mr-[1px] mt-0.5 inline-flex h-5 w-5 items-center justify-center rounded-l-md font-mono text-[10px] font-extrabold text-white shadow-sm"
            style={{
              backgroundColor: accentColor || "var(--accent)",
              transform: activeDrag === "end" ? "scale(1.12)" : "scale(1)",
            }}
          >
            B
          </span>
          <div className="h-full w-0.5" style={{ backgroundColor: accentColor || "var(--accent)" }} />
        </div>
      </div>

      <p className="text-[10px] leading-snug" style={{ color: "var(--text-faint)" }}>
        Geser pin <strong>A</strong> atau <strong>B</strong> langsung pada gelombang di atas, atau ketuk area lain untuk memindahkan posisi putar.
      </p>
    </div>
  );
}
