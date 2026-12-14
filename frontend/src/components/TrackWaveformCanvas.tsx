"use client";

import { useCallback, useEffect, useRef } from "react";
import { Download, Volume2, VolumeX } from "lucide-react";
import type { StemTrack } from "@/lib/audioEngine";

interface TrackWaveformCanvasProps {
  track: StemTrack;
  theme: "light" | "dark";
  isAudible: boolean;
  liveLevel: number;
  zoom: number;
  currentTime: number;
  duration: number;
  trimStart: number;
  trimEnd: number;
  showTrimRegion: boolean;
  registerScroller?: (id: string, el: HTMLDivElement | null) => void;
  onTimelineScroll?: (scrollLeft: number, source: HTMLDivElement) => void;
  onSeek: (time: number) => void;
  onToggleMute: () => void;
  onToggleSolo: () => void;
  onVolumeChange: (val: number) => void;
  onPanChange: (val: number) => void;
  onDownloadStem: () => void;
}

export default function TrackWaveformCanvas({
  track,
  theme,
  isAudible,
  liveLevel,
  zoom,
  currentTime,
  duration,
  trimStart,
  trimEnd,
  showTrimRegion,
  registerScroller,
  onTimelineScroll,
  onSeek,
  onToggleMute,
  onToggleSolo,
  onVolumeChange,
  onPanChange,
  onDownloadStem,
}: TrackWaveformCanvasProps) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const scrollerRef = useRef<HTMLDivElement | null>(null);
  const draggingRef = useRef(false);
  const touchStartRef = useRef<{ x: number; y: number } | null>(null);

  useEffect(() => {
    registerScroller?.(track.key, scrollerRef.current);
    return () => {
      registerScroller?.(track.key, null);
    };
  }, [registerScroller, track.key]);

  const drawWaveform = useCallback(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;

    const dpr = window.devicePixelRatio || 1;
    const rect = canvas.getBoundingClientRect();
    const width = Math.max(180, Math.floor(rect.width));
    const height = Math.max(68, Math.floor(rect.height));

    if (canvas.width !== width * dpr || canvas.height !== height * dpr) {
      canvas.width = width * dpr;
      canvas.height = height * dpr;
    }

    const isLight = theme === "light";

    ctx.save();
    ctx.scale(dpr, dpr);
    ctx.clearRect(0, 0, width, height);

    // Beat Grid Lines
    ctx.strokeStyle = isLight ? "rgba(24, 24, 22, 0.045)" : "rgba(255, 255, 255, 0.045)";
    ctx.lineWidth = 1;
    const gridCols = 16 * zoom;
    for (let i = 1; i < gridCols; i++) {
      const gx = Math.round((width / gridCols) * i) + 0.5;
      ctx.beginPath();
      ctx.moveTo(gx, 0);
      ctx.lineTo(gx, height);
      ctx.stroke();
    }

    const midY = height / 2;
    ctx.strokeStyle = isLight ? "rgba(24, 24, 22, 0.07)" : "rgba(255, 255, 255, 0.07)";
    ctx.beginPath();
    ctx.moveTo(0, midY);
    ctx.lineTo(width, midY);
    ctx.stroke();

    // Trim / Loop Region Highlight
    if (showTrimRegion && duration > 0) {
      const sx = (trimStart / duration) * width;
      const ex = (trimEnd / duration) * width;
      ctx.fillStyle = "rgba(223, 74, 38, 0.10)";
      ctx.fillRect(sx, 0, Math.max(2, ex - sx), height);

      ctx.strokeStyle = "#df4a26";
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.moveTo(sx, 0);
      ctx.lineTo(sx, height);
      ctx.moveTo(ex, 0);
      ctx.lineTo(ex, height);
      ctx.stroke();
    }

    // Mirrored High-DPI Waveform Bars (Adapts Density Cleanly to Zoom Width)
    const peaks = track.peaks;
    const count = peaks.length;
    const progressRatio = duration > 0 ? currentTime / duration : 0;
    const playheadX = progressRatio * width;

    const targetBars = Math.max(120, Math.min(count, Math.floor(width / 2.8)));
    const step = width / targetBars;
    const barW = Math.max(1.2, step - 1.1);
    const maxAmp = (height / 2) * 0.84;

    for (let i = 0; i < targetBars; i++) {
      const pStart = Math.floor((i * count) / targetBars);
      const pEnd = Math.max(pStart + 1, Math.floor(((i + 1) * count) / targetBars));
      let peakVal = 0;
      for (let p = pStart; p < pEnd && p < count; p++) {
        if (peaks[p] > peakVal) peakVal = peaks[p];
      }

      const x = i * step;
      const amp = Math.max(1.5, peakVal * maxAmp * (isAudible ? Math.max(0.25, track.volume) : 0.2));
      const isPlayed = x <= playheadX;

      if (!isAudible) {
        ctx.fillStyle = isLight ? "rgba(24, 24, 22, 0.12)" : "rgba(255, 255, 255, 0.12)";
      } else if (isPlayed) {
        ctx.fillStyle = track.color;
      } else {
        ctx.fillStyle = isLight ? `${track.color}55` : `${track.color}66`;
      }

      ctx.beginPath();
      ctx.roundRect(x, midY - amp, barW, amp * 2, 1.25);
      ctx.fill();
    }

    // Playhead
    if (duration > 0) {
      const headColor = isLight ? "#181816" : "#f4f3ef";
      ctx.strokeStyle = headColor;
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.moveTo(playheadX, 0);
      ctx.lineTo(playheadX, height);
      ctx.stroke();
    }

    ctx.restore();
  }, [track, theme, isAudible, zoom, currentTime, duration, trimStart, trimEnd, showTrimRegion]);

  useEffect(() => {
    drawWaveform();
  }, [drawWaveform]);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas || typeof ResizeObserver === "undefined") return;
    const observer = new ResizeObserver(() => {
      drawWaveform();
    });
    observer.observe(canvas);
    return () => observer.disconnect();
  }, [drawWaveform]);

  const scrubFromClientX = (clientX: number) => {
    const canvas = canvasRef.current;
    if (!canvas || duration <= 0) return;
    const rect = canvas.getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    onSeek(ratio * duration);
  };

  const meterPct = isAudible ? Math.round(liveLevel * 100) : 0;

  return (
    <div
      className="flex flex-col border-b last:border-b-0 lg:flex-row"
      style={{
        backgroundColor: "var(--bg-panel)",
        borderColor: "var(--border-subtle)",
        opacity: isAudible ? 1 : 0.65,
      }}
    >
      {/* Compact macOS Logic-Style Channel Header (~104px tall so 4 tracks fit at once!) */}
      <div
        className="relative flex w-full shrink-0 flex-col justify-between gap-2 border-b px-3.5 py-2.5 lg:w-64 lg:border-r lg:border-b-0"
        style={{ borderColor: "var(--border-subtle)" }}
      >
        <div
          className="absolute inset-y-0 left-0 w-1"
          style={{ backgroundColor: isAudible ? track.color : "var(--border-strong)" }}
        />

        {/* Row 1: Track Title + Tactile Mute / Solo / Download */}
        <div className="flex items-center justify-between gap-2 pl-1.5">
          <div className="min-w-0">
            <h3 className="truncate text-[13px] font-bold leading-tight" style={{ color: "var(--text-main)" }}>
              {track.label}
            </h3>
            <p className="truncate text-[11px]" style={{ color: "var(--text-faint)" }}>
              {track.subtitle}
            </p>
          </div>

          <div className="flex shrink-0 items-center gap-1">
            <button
              type="button"
              onClick={onToggleMute}
              title={track.muted ? "Nyalakan track" : "Bisukan track (Mute)"}
              className="h-6 rounded-md border px-1.5 font-mono text-[10px] font-bold transition"
              style={{
                backgroundColor: track.muted ? "var(--accent)" : "var(--bg-subtle)",
                borderColor: track.muted ? "var(--accent)" : "var(--border-subtle)",
                color: track.muted ? "#ffffff" : "var(--text-muted)",
              }}
            >
              M
            </button>
            <button
              type="button"
              onClick={onToggleSolo}
              title="Dengarkan track ini saja (Solo)"
              className="h-6 rounded-md border px-1.5 font-mono text-[10px] font-bold transition"
              style={{
                backgroundColor: track.solo ? "var(--ink-bg)" : "var(--bg-subtle)",
                borderColor: track.solo ? "var(--ink-bg)" : "var(--border-subtle)",
                color: track.solo ? "var(--ink-fg)" : "var(--text-muted)",
              }}
            >
              S
            </button>
            <button
              type="button"
              onClick={onDownloadStem}
              title={`Unduh ${track.downloadName}`}
              className="flex h-6 w-6 items-center justify-center rounded-md border transition hover:opacity-80"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-main)",
              }}
            >
              <Download className="h-3 w-3" />
            </button>
          </div>
        </div>

        {/* Row 2: Live LED Meter + Volume Slider */}
        <div className="space-y-1.5 pl-1.5">
          <div className="h-1 w-full overflow-hidden rounded-full" style={{ backgroundColor: "var(--bg-subtle)" }}>
            <div
              className="h-full rounded-full transition-[width] duration-75"
              style={{
                width: `${meterPct}%`,
                backgroundColor: meterPct > 86 ? "#df4a26" : track.color,
              }}
            />
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onToggleMute}
              style={{ color: !isAudible ? "var(--accent)" : "var(--text-faint)" }}
              aria-label="Bisukan suara"
            >
              {!isAudible || track.volume === 0 ? (
                <VolumeX className="h-3.5 w-3.5" />
              ) : (
                <Volume2 className="h-3.5 w-3.5" />
              )}
            </button>
            <input
              type="range"
              min="0"
              max="1.25"
              step="0.01"
              value={track.muted ? 0 : track.volume}
              onChange={(e) => onVolumeChange(parseFloat(e.target.value))}
              className="h-1 flex-1 cursor-pointer"
              aria-label={`Volume ${track.label}`}
            />
            <span
              className="w-8 shrink-0 text-right font-mono text-[10px] font-semibold tabular-nums"
              style={{ color: "var(--text-muted)" }}
            >
              {track.muted ? "0%" : `${Math.round(track.volume * 100)}%`}
            </span>
          </div>

          {/* Row 3: Crisp Non-Wrapping Balance (L - R) */}
          <div className="flex items-center gap-2">
            <span
              className="shrink-0 whitespace-nowrap font-mono text-[10px] font-semibold"
              style={{ color: "var(--text-faint)" }}
            >
              L–R
            </span>
            <input
              type="range"
              min="-1"
              max="1"
              step="0.05"
              value={track.pan}
              onChange={(e) => onPanChange(parseFloat(e.target.value))}
              className="h-1 flex-1 cursor-pointer"
              aria-label={`Keseimbangan Kiri-Kanan ${track.label}`}
            />
            <span
              className="w-8 shrink-0 text-right font-mono text-[10px] tabular-nums"
              style={{ color: "var(--text-faint)" }}
            >
              {Math.abs(track.pan) < 0.05
                ? "C"
                : track.pan < 0
                ? `L${Math.round(Math.abs(track.pan) * 100)}`
                : `R${Math.round(track.pan * 100)}`}
            </span>
          </div>
        </div>
      </div>

      {/* Right Timeline Waveform Canvas */}
      <div
        ref={scrollerRef}
        onScroll={(e) => onTimelineScroll?.(e.currentTarget.scrollLeft, e.currentTarget)}
        className="relative min-h-[96px] min-w-0 flex-1 overflow-x-auto px-2 py-1.5"
        style={{ backgroundColor: "var(--bg-canvas)" }}
      >
        <div style={{ width: `${zoom * 100}%`, minWidth: "100%" }}>
          <canvas
            ref={canvasRef}
            onPointerDown={(e) => {
              if (e.pointerType === "touch" && zoom > 1) {
                touchStartRef.current = { x: e.clientX, y: e.clientY };
                return;
              }
              draggingRef.current = true;
              try {
                e.currentTarget.setPointerCapture(e.pointerId);
              } catch {
                // ignore
              }
              scrubFromClientX(e.clientX);
            }}
            onPointerMove={(e) => {
              if (draggingRef.current) scrubFromClientX(e.clientX);
            }}
            onPointerUp={(e) => {
              if (touchStartRef.current) {
                const dx = Math.abs(e.clientX - touchStartRef.current.x);
                const dy = Math.abs(e.clientY - touchStartRef.current.y);
                touchStartRef.current = null;
                if (dx < 10 && dy < 10) {
                  scrubFromClientX(e.clientX);
                }
              }
              draggingRef.current = false;
            }}
            onPointerCancel={() => {
              touchStartRef.current = null;
              draggingRef.current = false;
            }}
            className={`block h-[84px] w-full cursor-pointer select-none ${
              zoom === 1 ? "touch-pan-y" : "touch-pan-x touch-pan-y"
            }`}
          />
        </div>
      </div>
    </div>
  );
}
