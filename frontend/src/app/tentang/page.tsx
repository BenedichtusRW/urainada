import type { Metadata } from "next";
import Link from "next/link";
import { ArrowRight, Coffee, Cpu, Download, Lock, Palette, Puzzle } from "lucide-react";
import SeoSubpageShell from "@/components/SeoSubpageShell";
import UraiNadaLogo from "@/components/UraiNadaLogo";
import { GITHUB_PROFILE_URL, SOCIABUZZ_SUPPORT_URL } from "@/components/SupportFooter";

export const metadata: Metadata = {
  title: "Tentang UraiNada — Filosofi, Privasi & Teknologi Audio AI",
  description:
    "Kenali UraiNada (Urai Nada), aplikasi studio audio & pemisah vokal AI gratis tanpa login buatan ben_dev. Pelajari filosofi logo Gelombang UN, 3 tema warna, serta arsitektur privasi lokal & cloud.",
  keywords: [
    "tentang urainada",
    "apa itu urainada",
    "urai nada",
    "ben_dev",
    "pemisah vokal ai indonesia",
    "htdemucs webgpu",
  ],
  alternates: {
    canonical: "/tentang",
  },
  openGraph: {
    title: "Tentang UraiNada — Filosofi, Privasi & Teknologi Audio AI",
    description:
      "Filosofi logo Gelombang UN, 3 tema warna (Studio Emas, Prisma Indigo, Resonansi Teal), dan cara kerja privasi pemisah vokal AI UraiNada.",
    url: "https://urainada.bened.web.id/tentang",
  },
};

const PALETTES = [
  {
    name: "Studio Emas",
    swatch: "#d97706",
    hi: "#fbbf24",
    meaning: "Terinspirasi lampu indikator hangat perangkat audio analog & mixer studio profesional.",
  },
  {
    name: "Prisma Indigo",
    swatch: "#4f46e5",
    hi: "#818cf8",
    meaning: "Melambangkan presisi kecerdasan buatan yang memecah satu spektrum lagu menjadi jalur instrumen jernih.",
  },
  {
    name: "Resonansi Teal",
    swatch: "#0d9488",
    hi: "#2dd4bf",
    meaning: "Menghadirkan nuansa akustik yang tenang dan nyaman di mata untuk sesi penyuntingan panjang.",
  },
];

export default function TentangPage() {
  return (
    <SeoSubpageShell
      activePath="/tentang"
      breadcrumbLabel="Tentang UraiNada"
      ctaHref="/"
      ctaLabel="Buka UraiNada"
    >
      <section className="flex flex-col items-start gap-5 sm:flex-row sm:items-center">
        <UraiNadaLogo className="h-16 w-16 shrink-0" />
        <div className="space-y-2">
          <h1 className="text-3xl font-extrabold tracking-tight sm:text-4xl">
            Tentang UraiNada (Urai Nada)
          </h1>
          <p className="max-w-3xl text-sm leading-relaxed sm:text-base" style={{ color: "var(--text-muted)" }}>
            <strong style={{ color: "var(--text-main)" }}>UraiNada</strong> adalah aplikasi web studio
            audio dan pemisah vokal AI gratis tanpa login buatan{" "}
            <a
              href={GITHUB_PROFILE_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="font-bold underline underline-offset-4"
              style={{ color: "var(--text-main)" }}
            >
              ben_dev
            </a>
            . Dirancang agar siapa pun — musisi, penyanyi karaoke, hingga kreator konten — bisa
            mengurai vokal dan instrumen musik (2, 4, hingga 6 track) serta memutar playlist efek
            Slowed + Reverb langsung dari browser.
          </p>
        </div>
      </section>

      <section
        className="space-y-4 rounded-3xl border p-6"
        style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
      >
        <div className="flex items-center gap-2">
          <Palette className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h2 className="text-lg font-extrabold">Filosofi Logo Gelombang UN &amp; 3 Tema Warna</h2>
        </div>
        <p className="text-sm leading-relaxed" style={{ color: "var(--text-muted)" }}>
          Logo permanen UraiNada berbentuk satu gelombang sinus audio simetris 180 derajat di atas
          kotak Obsidian gelap: sisi kiri putih membentuk huruf <strong style={{ color: "var(--text-main)" }}>U</strong>{" "}
          (<em>Urai</em> — musik latar), sisi kanan emas membentuk huruf{" "}
          <strong style={{ color: "var(--accent-text)" }}>n</strong> (<em>Nada</em> — vokal yang
          dipisahkan), dengan celah pemisah tepat di tengah sebagai simbol pemisahan stem yang presisi.
        </p>
        <div className="grid grid-cols-1 gap-3 pt-1 sm:grid-cols-3">
          {PALETTES.map((p) => (
            <div
              key={p.name}
              className="space-y-2 rounded-2xl border p-4"
              style={{ backgroundColor: "var(--bg-canvas)", borderColor: "var(--border-subtle)" }}
            >
              <div className="flex items-center gap-2">
                <span className="h-3.5 w-3.5 rounded-full" style={{ backgroundColor: p.swatch }} />
                <span className="h-2.5 w-2.5 rounded-full" style={{ backgroundColor: p.hi }} />
                <span className="text-xs font-extrabold">{p.name}</span>
              </div>
              <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
                {p.meaning}
              </p>
            </div>
          ))}
        </div>
      </section>

      <section className="grid grid-cols-1 gap-4 md:grid-cols-2">
        <div
          className="space-y-2.5 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <div className="flex items-center gap-2">
            <Cpu className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
            <h2 className="text-base font-extrabold">Arsitektur Hybrid AI (Lokal &amp; Cloud)</h2>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Di Laptop/PC, model AI HTDemucs (ONNX WebGPU FP16 &amp; multi-thread WASM) berjalan 100%
            lokal di browser pengguna tanpa antrean server. Di HP, pemisahan dibantu Cloud AI GPU
            ringan agar memori RAM HP tetap aman dan bebas crash.
          </p>
        </div>

        <div
          className="space-y-2.5 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <div className="flex items-center gap-2">
            <Lock className="h-5 w-5 text-emerald-500" />
            <h2 className="text-base font-extrabold">Privasi Audio Tanpa Login</h2>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Tidak ada pendaftaran akun maupun pelacakan koleksi lagu. Di mode lokal dan tab Playlist,
            audio tidak pernah meninggalkan perangkat. Di mode Cloud AI HP, file lagu asli langsung
            dihapus setelah selesai dan hasil sementara hangus otomatis dalam 30 menit.
          </p>
        </div>
      </section>

      <section
        className="flex flex-col items-start justify-between gap-4 rounded-3xl border p-6 sm:flex-row sm:items-center"
        style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
      >
        <div className="space-y-1.5">
          <div className="flex items-center gap-2">
            <Puzzle className="h-4 w-4" style={{ color: "var(--accent-text)" }} />
            <h2 className="text-base font-extrabold">Ekstensi Browser UraiNada FX (Desktop)</h2>
          </div>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Terapkan Slowed + Reverb, Nightcore, Bass Boost, Konser, dan Equalizer 3-Band langsung
            di YouTube, YouTube Music, SoundCloud, serta Spotify Web (Chrome, Brave, Edge) — 100%
            lokal tanpa server.
          </p>
        </div>
        <div className="flex shrink-0 flex-wrap gap-2">
          <a
            href="/downloads/UraiNada-FX-v1.1.1.zip"
            download="UraiNada-FX-v1.1.1.zip"
            className="inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-bold text-white transition hover:opacity-90"
            style={{ backgroundColor: "var(--accent)" }}
          >
            <Download className="h-3.5 w-3.5" />
            <span>Unduh Ekstensi (.zip)</span>
          </a>
          <a
            href="https://github.com/BenedichtusRW/urainada/tree/main/extension"
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1.5 rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
            style={{
              backgroundColor: "var(--bg-canvas)",
              borderColor: "var(--border-strong)",
              color: "var(--text-main)",
            }}
          >
            <span>Panduan Pasang</span>
            <ArrowRight className="h-3.5 w-3.5" />
          </a>
        </div>
      </section>

      <section
        className="flex flex-col items-start justify-between gap-4 rounded-3xl border p-6 sm:flex-row sm:items-center"
        style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
      >
        <div className="space-y-1">
          <h2 className="text-base font-extrabold">Open Source &amp; Didukung Komunitas</h2>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Semua fitur UraiNada gratis tanpa iklan. Kode sumber tersedia di GitHub dan donasi lewat
            SociaBuzz dipakai langsung untuk biaya sewa VPS &amp; server AI GPU.
          </p>
        </div>
        <div className="flex shrink-0 flex-wrap gap-2">
          <a
            href="https://github.com/BenedichtusRW/urainada"
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1.5 rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
            style={{
              backgroundColor: "var(--bg-canvas)",
              borderColor: "var(--border-strong)",
              color: "var(--text-main)",
            }}
          >
            <span>GitHub Repo</span>
            <ArrowRight className="h-3.5 w-3.5" />
          </a>
          <a
            href={SOCIABUZZ_SUPPORT_URL}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1.5 rounded-xl px-4 py-2 text-xs font-bold text-white transition hover:opacity-90"
            style={{ backgroundColor: "var(--accent)" }}
          >
            <Coffee className="h-3.5 w-3.5" />
            <span>Bantu Biaya VPS</span>
          </a>
        </div>
      </section>

      <div className="flex flex-wrap gap-3">
        <Link
          href="/pemisah-vokal"
          className="text-xs font-bold underline underline-offset-4"
          style={{ color: "var(--accent-text)" }}
        >
          Panduan Pemisah Vokal AI (2, 4, 6 Track)
        </Link>
        <span style={{ color: "var(--text-faint)" }}>·</span>
        <Link
          href="/slowed-reverb"
          className="text-xs font-bold underline underline-offset-4"
          style={{ color: "var(--accent-text)" }}
        >
          Panduan Pemutar Playlist Slowed + Reverb
        </Link>
      </div>
    </SeoSubpageShell>
  );
}
