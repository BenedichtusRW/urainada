import type { Metadata } from "next";
import Link from "next/link";
import { ArrowRight, Download, ListMusic, Sliders } from "lucide-react";
import SeoSubpageShell from "@/components/SeoSubpageShell";

export const metadata: Metadata = {
  title: "Pemutar Playlist Slowed + Reverb, Nightcore & Bass Boost Online",
  description:
    "Putar 10 hingga 100 lagu lokal sekaligus dengan efek Slowed + Reverb, Nightcore, Bass Boost, Lo-Fi, Konser, dan 3-Band EQ gratis tanpa unggah, plus unduh satuan MP3/WAV atau arsip ZIP di UraiNada.",
  keywords: [
    "slowed reverb online",
    "slowed reverb playlist",
    "nightcore generator online",
    "bass boost mp3 online",
    "pemutar lagu slowed reverb gratis",
    "download slowed reverb zip",
    "urainada",
    "urai nada",
  ],
  alternates: {
    canonical: "/slowed-reverb",
  },
  openGraph: {
    title: "Pemutar Playlist Slowed + Reverb, Nightcore & Bass Boost | UraiNada",
    description:
      "Putar puluhan lagu dari perangkat secara lokal dengan efek Slowed + Reverb, Nightcore, Bass Boost, Lo-Fi, dan unduh satuan atau massal (.zip).",
    url: "https://urainada.bened.web.id/slowed-reverb",
  },
};

const PRESETS = [
  {
    name: "Slowed + Reverb",
    detail: "Memperlambat tempo secara halus dan menambah gema aula lembut untuk nuansa santai malam hari.",
  },
  {
    name: "Nightcore",
    detail: "Menaikkan kecepatan dan tinggi nada sekaligus agar lagu terasa energik dan cerah.",
  },
  {
    name: "Bass Boost",
    detail: "Mempertebal frekuensi rendah 120 Hz dengan Penjaga Volume (Limiter) aktif agar suara tetap jernih anti-pecah.",
  },
  {
    name: "Lo-Fi & Konser",
    detail: "Preset hangat ala kaset retro atau panggung konser luas yang otomatis berlaku ke seluruh antrean playlist.",
  },
];

export default function SlowedReverbPage() {
  return (
    <SeoSubpageShell
      activePath="/slowed-reverb"
      breadcrumbLabel="Slowed + Reverb Playlist"
      ctaHref="/?mode=playlist"
      ctaLabel="Buka Pemutar Playlist"
    >
      <section className="space-y-4">
        <span
          className="inline-flex items-center gap-1.5 rounded-full border px-3 py-1 font-mono text-[11px] font-bold"
          style={{
            backgroundColor: "var(--accent-soft)",
            borderColor: "var(--accent)",
            color: "var(--accent-text)",
          }}
        >
          100% Lokal di Browser · Tanpa Unggah · Ekspor MP3 / WAV / ZIP
        </span>
        <h1 className="text-3xl font-extrabold tracking-tight sm:text-4xl">
          Pemutar Playlist Slowed + Reverb, Nightcore &amp; Bass Boost Gratis
        </h1>
        <p className="max-w-3xl text-sm leading-relaxed sm:text-base" style={{ color: "var(--text-muted)" }}>
          Pilih 10 sampai 100 lagu MP3, WAV, FLAC, OGG, M4A, AAC, atau OPUS langsung dari File Manager
          HP atau folder laptop di <strong style={{ color: "var(--text-main)" }}>UraiNada</strong>.
          Semua efek berjalan real-time langsung di memori perangkat tanpa batas ukuran file dan tanpa
          mengunggah lagu ke server.
        </p>
        <div className="flex flex-wrap gap-3 pt-2">
          <Link
            href="/?mode=playlist"
            className="inline-flex items-center gap-2 rounded-xl px-5 py-3 text-sm font-bold text-white transition hover:opacity-90"
            style={{ backgroundColor: "var(--accent)" }}
          >
            <span>Buka Pemutar Efek Playlist</span>
            <ArrowRight className="h-4 w-4" />
          </Link>
          <Link
            href="/pemisah-vokal"
            className="inline-flex items-center gap-2 rounded-xl border px-5 py-3 text-sm font-bold transition hover:opacity-85"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-strong)",
              color: "var(--text-main)",
            }}
          >
            <span>Lihat Pemisah Vokal AI</span>
          </Link>
        </div>
      </section>

      <section className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        {PRESETS.map((p) => (
          <div
            key={p.name}
            className="space-y-2 rounded-2xl border p-5"
            style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
          >
            <h2 className="text-base font-extrabold" style={{ color: "var(--accent-text)" }}>
              {p.name}
            </h2>
            <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
              {p.detail}
            </p>
          </div>
        ))}
      </section>

      <section className="grid grid-cols-1 gap-4 md:grid-cols-3">
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <ListMusic className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Streaming Hemat RAM</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Lagu diputar secara streaming langsung dari file lokal lengkap dengan Shuffle, Ulang
            Semua/Satu, dan kontrol layar kunci Media Session di HP.
          </p>
        </div>
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <Sliders className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Kurva EQ 3-Band &amp; Mode Pita</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Grafik kurva EQ interaktif (120 Hz · 1 kHz · 8 kHz), opsi Nada Terkunci vs Mode Pita
            Vinyl, serta Penjaga Volume agar tidak pernah pecah.
          </p>
        </div>
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <Download className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Unduh Satuan atau Bulk .ZIP</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Ekspor satu lagu atau seluruh playlist sekaligus dalam satu file arsip .ZIP berformat MP3
            (192 kbps) maupun WAV Lossless langsung di browser.
          </p>
        </div>
      </section>
    </SeoSubpageShell>
  );
}
