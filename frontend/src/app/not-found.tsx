import Link from "next/link";
import UraiNadaLogo from "@/components/UraiNadaLogo";

export default function NotFound() {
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
            404 · Halaman Tidak Ditemukan
          </span>
        </div>

        <div className="space-y-1.5">
          <h1 className="text-xl font-extrabold tracking-tight sm:text-2xl">
            Jalur audio ini tidak tersedia.
          </h1>
          <p className="text-xs leading-relaxed sm:text-sm" style={{ color: "var(--text-muted)" }}>
            Alamat yang kamu buka salah ketik atau sudah dipindahkan. Riwayat pemisahan dan draft editanmu di perangkat tetap aman.
          </p>
        </div>

        <div className="flex flex-col gap-2 pt-1">
          <Link
            href="/"
            className="inline-flex w-full items-center justify-center rounded-xl px-4 py-2.5 text-xs font-bold text-white transition hover:opacity-90 sm:text-sm"
            style={{ backgroundColor: "var(--accent)" }}
          >
            Buka Halaman Utama UraiNada
          </Link>
          <div className="grid grid-cols-2 gap-2">
            <Link
              href="/?mode=studio"
              className="inline-flex items-center justify-center rounded-xl border px-3 py-2 text-xs font-bold transition hover:opacity-85"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-main)",
              }}
            >
              Mode Studio
            </Link>
            <Link
              href="/?mode=playlist"
              className="inline-flex items-center justify-center rounded-xl border px-3 py-2 text-xs font-bold transition hover:opacity-85"
              style={{
                backgroundColor: "var(--bg-subtle)",
                borderColor: "var(--border-subtle)",
                color: "var(--text-main)",
              }}
            >
              Pemutar Playlist
            </Link>
          </div>
        </div>
      </div>
    </main>
  );
}
