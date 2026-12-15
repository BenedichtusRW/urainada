"use client";

import { useEffect, useRef, useState } from "react";
import type { StudioAudioEngine } from "@/lib/audioEngine";

interface SpectrumVisualizerProps {
  engineRef: React.MutableRefObject<StudioAudioEngine | null>;
  isPlaying: boolean;
  theme: "light" | "dark";
  palette?: "indigo" | "teal" | "gold";
}

export default function SpectrumVisualizer({
  engineRef,
  isPlaying,
  theme,
  palette = "indigo",
}: SpectrumVisualizerProps) {
  const [mode, setMode] = useState<"fft" | "scope">("fft");
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const vuLeftRef = useRef<HTMLDivElement | null>(null);
  const vuRightRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    let rafId = 0;
    const barCount = 28;
    const peaks = new Float32Array(barCount);
    const isLight = theme === "light";
    const accentHex =
      getComputedStyle(document.documentElement).getPropertyValue("--accent").trim() || "#4f46e5";

    const draw = () => {
      const dpr = window.devicePixelRatio || 1;
      const rect = canvas.getBoundingClientRect();
      const width = Math.max(96, Math.floor(rect.width));
      const height = Math.max(26, Math.floor(rect.height));

      if (canvas.width !== width * dpr || canvas.height !== height * dpr) {
        canvas.width = width * dpr;
        canvas.height = height * dpr;
      }

      ctx.save();
      ctx.scale(dpr, dpr);
      ctx.clearRect(0, 0, width, height);

      const engine = engineRef.current;
      const stereo = engine ? engine.getStereoLevels() : { left: 0, right: 0 };

      if (vuLeftRef.current) {
        vuLeftRef.current.style.width = `${Math.round(stereo.left * 100)}%`;
      }
      if (vuRightRef.current) {
        vuRightRef.current.style.width = `${Math.round(stereo.right * 100)}%`;
      }

      if (mode === "fft") {
        const freqData = engine && isPlaying ? engine.getFrequencyData() : null;
        const gap = 2;
        const barWidth = Math.max(2, (width - gap * (barCount - 1)) / barCount);

        for (let i = 0; i < barCount; i++) {
          let norm = 0.14;
          if (freqData && freqData.length > 0) {
            const binIdx = Math.min(
              freqData.length - 1,
              Math.floor(Math.pow(i / barCount, 1.35) * (freqData.length * 0.85))
            );
            norm = Math.max(0.14, freqData[binIdx] / 255);
          } else {
            // Subtle architectural idle wave silhouette so the bar never looks blank
            norm = 0.16 + Math.sin(i * 0.45) * 0.08 + Math.cos(i * 0.9) * 0.05;
          }

          if (norm > peaks[i]) peaks[i] = norm;
          else peaks[i] = Math.max(norm, peaks[i] - 0.018);

          const x = i * (barWidth + gap);
          const barH = norm * (height - 2);
          const y = height - barH;

          if (!isPlaying) {
            ctx.fillStyle = isLight ? "rgba(15, 23, 42, 0.2)" : "rgba(248, 250, 252, 0.22)";
          } else if (norm > 0.78) {
            ctx.fillStyle = accentHex;
          } else {
            ctx.fillStyle = isLight ? "#1e293b" : "#e2e8f0";
          }

          ctx.beginPath();
          ctx.roundRect(x, y, barWidth, barH, 1.25);
          ctx.fill();
        }
      } else {
        const td = engine && isPlaying ? engine.getTimeDomainData() : null;
        ctx.strokeStyle = isPlaying
          ? accentHex
          : isLight
          ? "rgba(15,23,42,0.32)"
          : "rgba(248,250,252,0.32)";
        ctx.lineWidth = 1.6;
        ctx.beginPath();
        const len = td ? td.length : 56;
        for (let i = 0; i < len; i++) {
          const x = (i / (len - 1)) * width;
          const v = td ? (td[i] - 128) / 128 : Math.sin(i * 0.25) * 0.15;
          const y = height / 2 + v * (height * 0.42);
          if (i === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        }
        ctx.stroke();
      }

      ctx.restore();
      rafId = requestAnimationFrame(draw);
    };

    rafId = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(rafId);
  }, [engineRef, isPlaying, mode, theme, palette]);

  return (
    <button
      type="button"
      onClick={() => setMode((m) => (m === "fft" ? "scope" : "fft"))}
      title="Klik untuk ganti tampilan Spektrum / Gelombang"
      className="hidden items-center gap-2.5 rounded-xl border px-2.5 py-1.5 transition sm:inline-flex"
      style={{
        backgroundColor: "var(--bg-canvas)",
        borderColor: "var(--border-subtle)",
      }}
    >
      <canvas ref={canvasRef} className="h-7 w-28 md:w-36" />
      <div
        className="flex w-14 flex-col gap-1 border-l pl-2.5"
        style={{ borderColor: "var(--border-subtle)" }}
      >
        <div className="flex items-center gap-1">
          <span className="font-mono text-[9px] font-bold" style={{ color: "var(--text-faint)" }}>
            L
          </span>
          <div className="h-1.5 flex-1 overflow-hidden rounded-full" style={{ backgroundColor: "var(--border-subtle)" }}>
            <div
              ref={vuLeftRef}
              className="h-full w-0 rounded-full transition-[width] duration-75"
              style={{ backgroundColor: "var(--accent)" }}
            />
          </div>
        </div>
        <div className="flex items-center gap-1">
          <span className="font-mono text-[9px] font-bold" style={{ color: "var(--text-faint)" }}>
            R
          </span>
          <div className="h-1.5 flex-1 overflow-hidden rounded-full" style={{ backgroundColor: "var(--border-subtle)" }}>
            <div
              ref={vuRightRef}
              className="h-full w-0 rounded-full transition-[width] duration-75"
              style={{ backgroundColor: "var(--accent)" }}
            />
          </div>
        </div>
      </div>
    </button>
  );
}
