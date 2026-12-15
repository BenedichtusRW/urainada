import type { Metadata } from "next";
import Link from "next/link";
import { ArrowRight, CheckCircle2, Layers, Scissors, Sliders } from "lucide-react";
import SeoSubpageShell from "@/components/SeoSubpageShell";

export const metadata: Metadata = {
  title: "Pemisah Vokal & Instrumen AI Gratis (2, 4, 6 Track)",
  description:
    "Pisahkan suara penyanyi (vokal), musik karaoke, drum, bass, gitar, dan piano dari lagu MP3, WAV, FLAC, OGG, dan M4A gratis tanpa login menggunakan AI HTDemucs di UraiNada.",
  keywords: [
    "pemisah vokal gratis",
    "hapus vokal lagu online",
    "buat karaoke online gratis",
    "pisah drum bass gitar piano",
    "pemisah lagu 6 track",
    "vocal remover indonesia",
    "urainada",
    "urai nada",
  ],
  alternates: {
    canonical: "/pemisah-vokal",
  },
  openGraph: {
    title: "Pemisah Vokal & Instrumen AI Gratis (2, 4, 6 Track) | UraiNada",
    description:
      "Urai suara penyanyi dan 6 instrumen musik (Vokal, Drum, Bass, Gitar, Piano, Lainnya) langsung di browser gratis tanpa login.",
    url: "https://urainada.bened.web.id/pemisah-vokal",
  },
};

const MODES = [
  {
    badge: "2 Track",
    title: "Karaoke & Acapella",
    desc: "Memisahkan Suara Penyanyi (Vokal) dan Musik Latar (Instrumental) secara bersih untuk karaoke, cover lagu, atau remix acapella.",
  },
  {
    badge: "4 Track",
    title: "Formasi Band Lengkap",
    desc: "Mengurai lagu menjadi 4 jalur terpisah: Vokal, Drum & Perkusi, Bass, serta Instrumen Lainnya — ideal untuk latihan band dan mixing ulang.",
  },
  {
    badge: "6 Track",
    title: "Ekstraksi Gitar & Piano",
    desc: "Ditenagai HTDemucs 6s untuk memisahkan hingga Gitar (akustik/elektrik) dan Piano/Keyboard secara mandiri beserta kontrol potong per track.",
  },
];

const STEPS = [
  "Buka file lagu MP3, WAV, FLAC, OGG, atau M4A (maks. 50 MB) langsung dari laptop atau HP tanpa perlu buat akun.",
  "Klik Pisah Vokal AI — di laptop berjalan 100% lokal di browser (tanpa unggah), sedangkan di HP memakai Cloud AI ringan anti-crash dengan penghapusan file otomatis.",
  "Atur volume, pan L-R, mute/solo, Equalizer, Reverb, Tempo & Nada, atau Potong Per Track (Mode Pro), lalu unduh hasil MP3 192 kbps maupun WAV Lossless.",
];

export default function PemisahVokalPage() {
  return (
    <SeoSubpageShell
      activePath="/pemisah-vokal"
      breadcrumbLabel="Pemisah Vokal AI"
      ctaHref="/?mode=simple"
      ctaLabel="Mulai Pisah Lagu"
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
          HTDemucs AI · 2 / 4 / 6 Track · Gratis Tanpa Login
        </span>
        <h1 className="text-3xl font-extrabold tracking-tight sm:text-4xl">
          Pemisah Vokal &amp; Instrumen Musik AI Gratis di Browser
        </h1>
        <p className="max-w-3xl text-sm leading-relaxed sm:text-base" style={{ color: "var(--text-muted)" }}>
          <strong style={{ color: "var(--text-main)" }}>UraiNada (Urai Nada)</strong> memisahkan suara
          penyanyi, drum, bass, gitar, dan piano dengan akurasi kualitas studio langsung dari browser
          tanpa instalasi aplikasi dan tanpa login.
        </p>
        <div className="flex flex-wrap gap-3 pt-2">
          <Link
            href="/?mode=simple"
            className="inline-flex items-center gap-2 rounded-xl px-5 py-3 text-sm font-bold text-white transition hover:opacity-90"
            style={{ backgroundColor: "var(--accent)" }}
          >
            <span>Buka Mode Mudah (Karaoke)</span>
            <ArrowRight className="h-4 w-4" />
          </Link>
          <Link
            href="/?mode=studio"
            className="inline-flex items-center gap-2 rounded-xl border px-5 py-3 text-sm font-bold transition hover:opacity-85"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-strong)",
              color: "var(--text-main)",
            }}
          >
            <span>Buka Studio 6 Track</span>
          </Link>
        </div>
      </section>

      <section className="grid grid-cols-1 gap-4 md:grid-cols-3">
        {MODES.map((m) => (
          <div
            key={m.badge}
            className="space-y-2.5 rounded-2xl border p-5"
            style={{
              backgroundColor: "var(--bg-panel)",
              borderColor: "var(--border-subtle)",
            }}
          >
            <span
              className="inline-block rounded-lg px-2.5 py-1 font-mono text-xs font-extrabold"
              style={{ backgroundColor: "var(--accent-soft)", color: "var(--accent-text)" }}
            >
              {m.badge}
            </span>
            <h2 className="text-base font-extrabold">{m.title}</h2>
            <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
              {m.desc}
            </p>
          </div>
        ))}
      </section>

      <section
        className="space-y-4 rounded-3xl border p-6"
        style={{
          backgroundColor: "var(--bg-panel)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <h2 className="text-lg font-extrabold">Cara Memisahkan Vokal &amp; Musik di UraiNada</h2>
        <ol className="space-y-3 text-sm" style={{ color: "var(--text-muted)" }}>
          {STEPS.map((step, i) => (
            <li key={i} className="flex items-start gap-3">
              <span
                className="flex h-6 w-6 shrink-0 items-center justify-center rounded-full font-mono text-xs font-extrabold text-white"
                style={{ backgroundColor: "var(--accent)" }}
              >
                {i + 1}
              </span>
              <span className="leading-relaxed">{step}</span>
            </li>
          ))}
        </ol>
      </section>

      <section className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <Scissors className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Potong Per Track (Mode Pro)</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Atur waktu masuk/keluar atau heningkan bagian tengah pada instrumen tertentu tanpa
            memotong track lain, lengkap dengan Undo/Redo (Ctrl+Z / Ctrl+Y).
          </p>
        </div>
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <Sliders className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Studio EQ, Reverb &amp; Pitch</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Sesuaikan Bass 120 Hz, Mid 1 kHz, Treble 8 kHz, gema ruangan, tempo, hingga geser nada
            tanpa merusak kualitas audio sebelum ekspor MP3 atau WAV.
          </p>
        </div>
        <div
          className="space-y-2 rounded-2xl border p-5"
          style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
        >
          <Layers className="h-5 w-5" style={{ color: "var(--accent-text)" }} />
          <h3 className="text-sm font-extrabold">Draft &amp; Riwayat Lokal</h3>
          <p className="text-xs leading-relaxed" style={{ color: "var(--text-muted)" }}>
            Hasil pemisahan dan draft editan tersimpan otomatis di browser (hingga 5 lagu terakhir)
            sehingga tetap aman walau halaman tidak sengaja ter-refresh.
          </p>
        </div>
      </section>

      <section
        className="flex flex-col items-start justify-between gap-4 rounded-3xl border p-6 sm:flex-row sm:items-center"
        style={{ backgroundColor: "var(--bg-panel)", borderColor: "var(--border-subtle)" }}
      >
        <div className="space-y-1">
          <p className="flex items-center gap-2 text-sm font-extrabold">
            <CheckCircle2 className="h-4 w-4 text-emerald-500" />
            Mau sekalian bikin playlist Slowed + Reverb atau Nightcore?
          </p>
          <p className="text-xs" style={{ color: "var(--text-muted)" }}>
            Coba fitur Pemutar Efek Playlist lokal untuk memutar dan mengunduh banyak lagu sekaligus.
          </p>
        </div>
        <Link
          href="/slowed-reverb"
          className="inline-flex shrink-0 items-center gap-1.5 rounded-xl border px-4 py-2 text-xs font-bold transition hover:opacity-85"
          style={{
            backgroundColor: "var(--bg-canvas)",
            borderColor: "var(--border-strong)",
            color: "var(--text-main)",
          }}
        >
          <span>Lihat Pemutar Slowed + Reverb</span>
          <ArrowRight className="h-3.5 w-3.5" />
        </Link>
      </section>
    </SeoSubpageShell>
  );
}
