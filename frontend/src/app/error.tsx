"use client";

import UraiNadaLogo from "@/components/UraiNadaLogo";

export default function GlobalRouteError({
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  return (
    <main
      className="flex min-h-screen flex-col items-center justify-center px-4 py-12"
      style={{
        backgroundColor: "var(--bg-app)",
        color: "var(--text-main)",
      }}
    >
      <div
        className="w-full max-w-md space-y-5 rounded-3xl border p-6 text-center sm:p-8"
        style={{
          backgroundColor: "var(--bg-panel)",
          borderColor: "var(--border-subtle)",
          boxShadow: "var(--shadow-card)",
        }}
      >
        <div className="flex flex-col items-center gap-3">
          <UraiNadaLogo className="h-12 w-12" />
          <span
            className="rounded-full border px-3 py-1 font-mono text-[10px] font-bold uppercase tracking-wider"
            style={{
              backgroundColor: "var(--bg-subtle)",
              borderColor: "var(--border-subtle)",
              color: "var(--accent-text)",
            }}
          >
            Pemulihan Sesi Aman
          </span>
        </div>

        <div className="space-y-1.5">
          <h1 className="text-xl font-extrabold tracking-tight sm:text-2xl">
            Tampilan sempat terhenti sementara.
          </h1>
          <p className="text-xs leading-relaxed sm:text-sm" style={{ color: "var(--text-muted)" }}>
            Draft editan Studio, riwayat pemisahan, dan cache antrean Playlist 24 jam kamu tetap tersimpan aman di perangkat.
          </p>
        </div>

        <div className="flex flex-col gap-2 pt-1">
          <button
            type="button"
            onClick={() => reset()}
            className="inline-flex w-full items-center justify-center rounded-xl px-4 py-2.5 text-xs font-bold text-white transition hover:opacity-90 sm:text-sm"
            style={{ backgroundColor: "var(--accent)" }}
          >
            Pulihkan Tampilan Sekarang
          </button>
          <button
            type="button"
            onClick={() => window.location.assign("/")}
            className="inline-flex w-full items-center justify-center rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
            style={{
              backgroundColor: "var(--bg-subtle)",
              borderColor: "var(--border-subtle)",
              color: "var(--text-main)",
            }}
          >
            Muat Ulang dari Halaman Utama
          </button>
        </div>
      </div>
    </main>
  );
}
