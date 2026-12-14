"use client";

import type { EqSettings, StudioFxSettings } from "@/lib/audioEngine";
import { MicOff, RotateCcw, Shield, Waves } from "lucide-react";

interface EqPanelProps {
  eq: EqSettings;
  fx: StudioFxSettings;
  theme: "light" | "dark";
  hasOriginalTrack: boolean;
  hasVocalsTrack: boolean;
  isStemKaraokeOn: boolean;
  onToggleStemKaraoke: () => void;
  onChangeEq: (next: EqSettings) => void;
  onChangeFx: (next: StudioFxSettings) => void;
}

const EQ_PRESETS: Array<{ name: string; values: EqSettings }> = [
  { name: "Netral", values: { bass: 0, mid: 0, treble: 0 } },
  { name: "Bass Kuat", values: { bass: 7, mid: -1, treble: 2 } },
  { name: "Vokal Jernih", values: { bass: -2, mid: 5, treble: 4 } },
  { name: "Hangat", values: { bass: 5, mid: 1, treble: 4 } },
  { name: "Radio", values: { bass: -6, mid: 4, treble: -7 } },
];

export default function EqPanel({
  eq,
  fx,
  theme,
  hasOriginalTrack,
  hasVocalsTrack,
  isStemKaraokeOn,
  onToggleStemKaraoke,
  onChangeEq,
  onChangeFx,
}: EqPanelProps) {
  const canToggleKaraoke = hasOriginalTrack || hasVocalsTrack;
  const isKaraokeActive = hasOriginalTrack ? fx.karaokeCenterCut : isStemKaraokeOn;
  const mapY = (db: number) => 50 - (db / 12) * 35;
  const yBass = mapY(eq.bass);
  const yMid = mapY(eq.mid);
  const yTreble = mapY(eq.treble);

  const pathD = `M 0 ${yBass} C 50 ${yBass}, 95 ${yBass}, 140 ${yMid} C 185 ${yMid}, 220 ${yTreble}, 280 ${yTreble}`;
  const areaD = `${pathD} L 280 100 L 0 100 Z`;
  const gridStroke = theme === "light" ? "rgba(24,24,22,0.08)" : "rgba(255,255,255,0.08)";
  const midLineStroke = theme === "light" ? "rgba(24,24,22,0.18)" : "rgba(255,255,255,0.18)";

  return (
    <div className="space-y-4">
      {/* Frequency Response Curve */}
      <div
        className="overflow-hidden rounded-xl border p-2.5"
        style={{
          backgroundColor: "var(--bg-canvas)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <svg viewBox="0 0 280 100" className="h-24 w-full" preserveAspectRatio="none">
          <defs>
            <linearGradient id="eqFillWarm" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#df4a26" stopOpacity="0.24" />
              <stop offset="100%" stopColor="#df4a26" stopOpacity="0.0" />
            </linearGradient>
          </defs>
          <line x1="0" y1="15" x2="280" y2="15" stroke={gridStroke} strokeDasharray="3 3" />
          <line x1="0" y1="50" x2="280" y2="50" stroke={midLineStroke} />
          <line x1="0" y1="85" x2="280" y2="85" stroke={gridStroke} strokeDasharray="3 3" />

          <path d={areaD} fill="url(#eqFillWarm)" />
          <path d={pathD} fill="none" stroke="#df4a26" strokeWidth="2.25" />

          <circle cx="48" cy={yBass} r="4" fill="#df4a26" />
          <circle cx="140" cy={yMid} r="4" fill="#df4a26" />
          <circle cx="232" cy={yTreble} r="4" fill="#df4a26" />
        </svg>
        <div
          className="mt-1 flex justify-between px-2 font-mono text-[10px]"
          style={{ color: "var(--text-faint)" }}
        >
          <span>120Hz</span>
          <span>1kHz</span>
          <span>8kHz</span>
        </div>
      </div>

      {/* Presets */}
      <div className="flex flex-wrap gap-1.5">
        {EQ_PRESETS.map((p) => {
          const isSelected =
            eq.bass === p.values.bass &&
            eq.mid === p.values.mid &&
            eq.treble === p.values.treble;
          return (
            <button
              key={p.name}
              type="button"
              onClick={() => onChangeEq(p.values)}
              className="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1 text-[11px] font-semibold transition"
              style={{
                backgroundColor: isSelected ? "var(--ink-bg)" : "var(--bg-subtle)",
                borderColor: isSelected ? "var(--ink-bg)" : "var(--border-subtle)",
                color: isSelected ? "var(--ink-fg)" : "var(--text-main)",
              }}
            >
              {isSelected && (
                <span
                  className="h-1.5 w-1.5 rounded-full"
                  style={{ backgroundColor: "var(--accent)" }}
                />
              )}
              {p.name}
            </button>
          );
        })}
      </div>

      {/* 3-Band EQ Sliders */}
      <div
        className="space-y-3 rounded-xl border p-3.5"
        style={{
          backgroundColor: "var(--bg-canvas)",
          borderColor: "var(--border-subtle)",
        }}
      >
        {[
          { key: "bass" as const, label: "Bass (120 Hz)" },
          { key: "mid" as const, label: "Vokal / Tengah (1 kHz)" },
          { key: "treble" as const, label: "Treble / Jernih (8 kHz)" },
        ].map((band) => (
          <div key={band.key} className="space-y-1">
            <div className="flex items-center justify-between text-xs">
              <span className="font-semibold" style={{ color: "var(--text-main)" }}>
                {band.label}
              </span>
              <span className="font-mono font-bold tabular-nums" style={{ color: "var(--accent)" }}>
                {eq[band.key] > 0 ? `+${eq[band.key]}` : eq[band.key]} dB
              </span>
            </div>
            <input
              type="range"
              min="-12"
              max="12"
              step="0.5"
              value={eq[band.key]}
              onChange={(e) => onChangeEq({ ...eq, [band.key]: parseFloat(e.target.value) })}
              className="h-1.5 w-full cursor-pointer"
            />
          </div>
        ))}
      </div>

      {/* Studio Reverb */}
      <div
        className="space-y-2 rounded-xl border p-3.5"
        style={{
          backgroundColor: "var(--bg-canvas)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-1.5">
            <Waves className="h-3.5 w-3.5" style={{ color: "var(--accent)" }} />
            <span className="text-xs font-semibold">Gema Ruang (Reverb)</span>
          </div>
          <span className="font-mono text-xs font-bold" style={{ color: "var(--accent)" }}>
            {Math.round(fx.reverbWet * 100)}%
          </span>
        </div>
        <input
          type="range"
          min="0"
          max="0.75"
          step="0.02"
          value={fx.reverbWet}
          onChange={(e) => onChangeFx({ ...fx, reverbWet: parseFloat(e.target.value) })}
          className="h-1.5 w-full cursor-pointer"
        />
      </div>

      {/* Limiter & Instant Karaoke Switches */}
      <div className="space-y-2">
        <button
          type="button"
          onClick={() => onChangeFx({ ...fx, limiterEnabled: !fx.limiterEnabled })}
          className="flex w-full items-center justify-between rounded-xl border px-3.5 py-2.5 text-left transition"
          style={{
            backgroundColor: fx.limiterEnabled ? "var(--accent-soft)" : "var(--bg-canvas)",
            borderColor: fx.limiterEnabled ? "var(--accent)" : "var(--border-subtle)",
          }}
        >
          <div className="flex items-center gap-2">
            <Shield
              className="h-4 w-4"
              style={{ color: fx.limiterEnabled ? "var(--accent)" : "var(--text-faint)" }}
            />
            <div>
              <p className="text-xs font-bold">Penjaga Volume (Limiter)</p>
              <p className="text-[10px]" style={{ color: "var(--text-muted)" }}>
                Mencegah suara pecah
              </p>
            </div>
          </div>
          <span
            className="rounded px-2 py-0.5 font-mono text-[10px] font-bold"
            style={{
              backgroundColor: fx.limiterEnabled ? "var(--accent)" : "var(--bg-subtle)",
              color: fx.limiterEnabled ? "#ffffff" : "var(--text-muted)",
            }}
          >
            {fx.limiterEnabled ? "ON" : "OFF"}
          </span>
        </button>

        <button
          type="button"
          onClick={() => {
            if (hasOriginalTrack) {
              onChangeFx({ ...fx, karaokeCenterCut: !fx.karaokeCenterCut });
            } else if (hasVocalsTrack) {
              onToggleStemKaraoke();
            }
          }}
          disabled={!canToggleKaraoke}
          className="flex w-full items-center justify-between rounded-xl border px-3.5 py-2.5 text-left transition disabled:cursor-not-allowed disabled:opacity-45"
          style={{
            backgroundColor: isKaraokeActive ? "var(--accent-soft)" : "var(--bg-canvas)",
            borderColor: isKaraokeActive ? "var(--accent)" : "var(--border-subtle)",
          }}
        >
          <div className="flex items-center gap-2">
            <MicOff
              className="h-4 w-4"
              style={{ color: isKaraokeActive ? "var(--accent)" : "var(--text-faint)" }}
            />
            <div>
              <p className="text-xs font-bold">
                {hasOriginalTrack ? "Karaoke Cepat Lokal" : "Mode Karaoke (Hapus Vokal)"}
              </p>
              <p className="text-[10px]" style={{ color: "var(--text-muted)" }}>
                {hasOriginalTrack
                  ? "Reduksi vokal instan sebelum pisah AI"
                  : hasVocalsTrack
                  ? isKaraokeActive
                    ? "Track suara penyanyi sedang dibisukan"
                    : "Bisukan track suara penyanyi secara bersih"
                  : "Unggah atau muat lagu dulu"}
              </p>
            </div>
          </div>
          <span
            className="rounded px-2 py-0.5 font-mono text-[10px] font-bold"
            style={{
              backgroundColor: isKaraokeActive ? "var(--accent)" : "var(--bg-subtle)",
              color: isKaraokeActive ? "#ffffff" : "var(--text-muted)",
            }}
          >
            {isKaraokeActive ? "ON" : "OFF"}
          </span>
        </button>
      </div>

      {/* Reset Button */}
      <button
        type="button"
        onClick={() => {
          onChangeEq({ bass: 0, mid: 0, treble: 0 });
          onChangeFx({ reverbWet: 0, limiterEnabled: true, karaokeCenterCut: false });
        }}
        className="flex w-full items-center justify-center gap-1.5 rounded-xl border py-2 text-xs font-semibold transition"
        style={{
          backgroundColor: "var(--bg-subtle)",
          borderColor: "var(--border-subtle)",
          color: "var(--text-main)",
        }}
      >
        <RotateCcw className="h-3.5 w-3.5" />
        Reset Semua Efek
      </button>
    </div>
  );
}
