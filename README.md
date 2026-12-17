<div align="center">

<a href="https://urainada.bened.web.id">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./docs/banner-dark.png" />
    <source media="(prefers-color-scheme: light)" srcset="./docs/banner.png" />
    <img src="./docs/banner-dark.png" alt="UraiNada — Pemisah Vokal & Musik AI Kualitas Studio di Browser" width="100%" />
  </picture>
</a>

<br />
<br />

<a href="https://urainada.bened.web.id">
  <img src="https://img.shields.io/badge/Buka_Aplikasi-urainada.bened.web.id-18181b?style=for-the-badge&logo=vercel&logoColor=f59e0b" alt="Live Demo UraiNada" />
</a>
<a href="https://sociabuzz.com/benedichtus">
  <img src="https://img.shields.io/badge/Bantu_Biaya_VPS-SociaBuzz-d97706?style=for-the-badge&logo=buymeacoffee&logoColor=white" alt="Bantu Biaya VPS" />
</a>

<br />

![Next.js 15](https://img.shields.io/badge/Next.js-15.5-000000?style=flat-square&logo=nextdotjs&logoColor=white)
![React 19](https://img.shields.io/badge/React-19-149eca?style=flat-square&logo=react&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5-3178c6?style=flat-square&logo=typescript&logoColor=white)
![ONNX Runtime Web](https://img.shields.io/badge/ONNX_WebGPU_%2F_WASM-HTDemucs_6s-d97706?style=flat-square)
![PWA Offline Ready](https://img.shields.io/badge/PWA-Offline_Ready-6366f1?style=flat-square)
![License / Access](https://img.shields.io/badge/Gratis-Tanpa_Login-10b981?style=flat-square)

</div>

---

**UraiNada (Urai Nada)** adalah aplikasi web gratis tanpa login untuk memisahkan vokal dan instrumen musik dengan **AI HTDemucs (2, 4, dan 6 Track: Vokal, Drum, Bass, Gitar, Piano, dan Lainnya)** langsung di browser, dilengkapi **Studio Audio Mixer** dengan **Potong Per Track (Mode Pro), Undo/Redo 40 Langkah, & Auto-Save Draft**, serta **Pemutar Efek Playlist** (*Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, *Konser*, Equalizer visual, cache lokal tahan refresh 24 jam, dukungan **PWA Offline**, dan ekspor satuan maupun massal `.zip`).

> **English Summary:** UraiNada is a free, no-login, installable PWA studio web application for AI vocal and music stem separation (2, 4, and 6 tracks powered by HTDemucs), per-track arrangement cutting with 40-step Undo/Redo and auto-saved drafts, and a real-time local playlist audio effects player with 24-hour local queue resilience, offline playback support, and single-track or bulk `.zip` MP3/WAV export.

**Tautan Resmi:**
[**Aplikasi Utama**](https://urainada.bened.web.id) · [**Pemisah Vokal & Instrumen AI**](https://urainada.bened.web.id/pemisah-vokal) · [**Pemutar Playlist Slowed + Reverb**](https://urainada.bened.web.id/slowed-reverb) · [**Tentang & Filosofi UraiNada**](https://urainada.bened.web.id/tentang)

**Panduan Pemakaian:**
[**Indeks Panduan**](./docs/PANDUAN.md) · [**Website & PWA**](./docs/PANDUAN-WEBSITE.md) · [**Ekstensi Browser (UraiNada FX)**](./docs/PANDUAN-EKSTENSI.md) · [**APK Android (Lite & Pro)**](./docs/PANDUAN-ANDROID.md)

---

## Filosofi Logo & Sistem Warna

<div align="center">
  <img src="./docs/brand-philosophy.png" alt="Filosofi Logo D1 Gelombang UN dan Sistem 3 Tema Warna UraiNada" width="100%" />
</div>

<br />

### 1. Filosofi Logo Utama `D1 (Gelombang UN)`
Logo **UraiNada** dibangun dari **1 siklus gelombang audio sinus simetris 180 derajat** yang membawa 3 makna sekaligus dalam bentuk minimal (dan dihidupkan sebagai *Micro-Signature Intro* vektor `U -> n` 1x per sesi tab tanpa menghambat SEO/LCP):
- **Bentuk `U` + `n`:** lembah gelombang di kiri membentuk huruf **`U` (*Urai*)**, sedangkan puncak gelombang di kanan membentuk huruf **`n` (*Nada*)**.
- **Celah Pemisah Diagonal di Tengah:** melambangkan proses literal **mengurai** — membelah satu rekaman lagu utuh secara presisi menjadi lapisan vokal dan instrumen yang terpisah bersih.
- **Komposisi 3 Warna Permanen:**
  - **Hitam Obsidian (`#18181B`):** ruang rekaman kedap suara — hening, fokus, dan tanpa distraksi.
  - **Putih Murni (`#FFFFFF`) pada `U`:** kejernihan audio hasil pemisahan yang bersih tanpa noise.
  - **Emas Studio (`#F59E0B`) pada `n`:** nada utama / kualitas audio kelas studio yang berhasil diangkat dan disorot.

### 2. Filosofi 3 Tema Warna Live (Mode Gelap Default Netral `#0E0F12`)
Mode gelap bawaan UraiNada memakai dasar **arang netral** (`#0E0F12` latar / `#16181D` kartu) agar bebas bias warna, bebas silau OLED, dan nyaman dipandang lama — disinkronkan sebelum piksel pertama dilukis (*zero flash*) dengan 3 pilihan suasana aksen:

| Tema Warna | Aksen Utama / Teks Gelap | Filosofi & Suasana |
|---|---|---|
| **1. Studio Emas** *(Default)* | `#D97706` / `#FBBF24` | Terinspirasi **konsol mixing analog, lampu tabung amplifier, dan senar instrumen akustik** — hangat, klasik, dan menyatu penuh dengan logo Hitam-Putih-Emas. |
| **2. Prisma Indigo** | `#4F46E5` / `#818CF8` | Terinspirasi **prisma yang memecah cahaya menjadi spektrum** sekaligus nuansa **AI & malam hari** — cocok untuk multi-track dan *Slowed + Reverb*. |
| **3. Resonansi Teal** | `#0D9488` / `#2DD4BF` | Terinspirasi **gelombang air/akustik yang jernih**. Secara optik berada di tengah spektrum penglihatan manusia sehingga paling adem untuk sesi playlist berjam-jam. |

**Warna Semantik Universal (Berlaku di Semua Tema):**
- **Merah (`#DC2626` / `#F87171`):** seluruh aksi destruktif (`Hapus Semua`, `Hapus Cache`, dan hover ikon Sampah).
- **Hijau Emerald (`#10B981`):** status sistem sehat (`Online`, `Tersimpan`, `Unduhan Selesai!`).
- **Monokrom Kontras Tinggi:** tombol **Play / Putar Utama** dan tombol toggle **Terang / Gelap** agar langsung ditemukan dalam sepersekian detik.

---

## Ringkasan 3 Mode Utama

| Mode | Fungsi Utama | Jalur Proses | Biaya & Privasi |
|---|---|---|---|
| **Mudah** | Pemisahan cepat 2 / 4 / 6 Track, preset Karaoke / Vokal / Drum & Bass, lanjut cepat dari Riwayat, unduh MP3/WAV | Hybrid (Lokal di Laptop, Cloud AI di HP) | Gratis, tanpa login |
| **Studio** | Mixer multi-track penuh, Volume/Pan/Mute/Solo, Kurva EQ 3-Band, Reverb, Limiter, Tempo & Pitch, BPM/Nada, Metronome, **Potong Global & Per Track (Pro)**, **Undo/Redo 40 Langkah**, **Auto-Save Draft** | 100% Web Audio API lokal untuk seluruh efek | Gratis, file lokal tidak diunggah saat edit efek |
| **Playlist** | Putar 10–100 file audio lokal sekaligus dengan *Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, *Konser*, Kurva EQ, Limiter, serta unduh satuan & bulk `.zip` | 100% Streaming Web Audio API di perangkat (dipecah *lazy-load* agar muat awal HP ringan) | 0% upload ke server, cache lokal tahan refresh `1x24 jam`, hemat RAM HP |

---

## Arsitektur Hybrid Cerdas

```mermaid
flowchart LR
  U["Pengguna (Web / PWA Offline)"] --> D{"Jenis Perangkat & Fitur"}
  D -->|"Laptop / PC · Pisah AI"| B["AI Lokal di Browser (ONNX Runtime Web)"]
  B --> B1["2 & 4 Track: WebGPU FP16 (~88 MB)"]
  B --> B2["6 Track (Gitar & Piano): Web Worker WASM (~130 MB)"]
  D -->|"HP Android / iOS · Pisah AI"| C["Cloud AI Serverless (Modal + HTDemucs 6s)"]
  C --> C1["1x Proses -> Bebas Ganti 2 / 4 / 6 Track"]
  C1 --> C2["Riwayat MP3 Permanen + Draft Editan Lokal"]
  D -->|"Tab Playlist · Semua Perangkat"| P["Streaming DSP Lokal (~5 MB RAM)"]
  P --> P1["Cache Tahan Refresh 24 Jam (60 MB HP / 150 MB PC)"]
  P1 --> P2["Ekspor Satuan MP3/WAV & Bulk .zip"]
```

---

## Fitur Lengkap

### 1. Pemisah Vokal & Instrumen AI (2, 4, & 6 Track)
- **2 Track (Karaoke / Acapella):** Suara Penyanyi dan Musik / Instrumen.
- **4 Track (Band):** Vokal, Drum & Perkusi, Bass, dan Instrumen Lainnya.
- **6 Track (Lengkap):** Vokal, Drum, Bass, **Gitar**, **Piano & Keyboard**, dan Instrumen Lainnya.
- **Riwayat Permanen di Browser:** Hasil pemisahan tersimpan di `IndexedDB` perangkat (maks. 5 proyek terakhir) sehingga bisa dibuka ulang instan tanpa memisahkan ulang.

### 2. Studio Audio Mixer, Undo/Redo, Auto-Save Draft & Potong Per Track (Pro)
- **Gelombang Suara Interaktif:** Zoom `1x`, `2x`, `4x`, seek instan, meteran stereo L/R, spektrum FFT live, dan indikator mini-equalizer di tab navbar saat audio berputar di latar belakang.
- **Equalizer & Efek:** Kurva respons frekuensi 3-Band (`120 Hz`, `1 kHz`, `8 kHz`), preset cepat (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`), Hall Reverb, dan Penjaga Volume (`DynamicsCompressor` Limiter).
- **Potong & Loop A-B + Mode Pro Per Track:**
  - **Semua Track:** geser pin `A` & `B` langsung di gelombang suara, tombol `-0.5s/+0.5s`, `Set A/B di Sini` (`[` / `]`), dan preview `Putar A-B`.
  - **Per Track (Pro):** atur kapan tiap instrumen mulai berbunyi (`A`), berhenti (`B`), atau **heningkan beberapa bagian tengah** lalu masuk kembali, lengkap dengan konfirmasi pengaman sebelum mereset ke mode `Semua Track`.
- **Undo / Redo 40 Langkah & Auto-Save Draft:**
  - Mendukung `Ctrl+Z` / `Ctrl+Y` (`Ctrl+Shift+Z`) seperti aplikasi editor modern.
  - Seluruh setelan mixer, potongan Pro, EQ, dan Tempo otomatis tersimpan sebagai **Draft Lokal** per lagu + dilengkapi penahan salah refresh (`beforeunload`) selama ada editan yang belum diekspor.
- **Simpan Cepat:** pilih target penyimpanan di awal sebelum render (via File System Access API pada Chromium desktop) dengan encoding MP3 bertahap di Web Worker terpisah agar UI tetap mulus.

### 3. Pemutar Efek Playlist (0% Upload Server + Cache Lokal 1x24 Jam)
- Mendukung input `MP3`, `WAV`, `FLAC`, `OGG`, `M4A`, `AAC`, `OPUS`, dan `WEBM` (pilih banyak file atau satu folder).
- **Tahan Refresh 1x24 Jam (*Zero-Lag*):** antrean lagu disimpan bergiliran satu per satu di background ke `IndexedDB` perangkat (batas aman **`60 MB` / 15 lagu di HP** dan **`150 MB` / 35 lagu di Laptop**) beserta setelan efek terakhir, lalu **dihapus bersih otomatis setelah 24 jam**.
- Kontrol lengkap: **Putar/Jeda**, **Prev/Next**, **Auto-Next**, **Shuffle**, **Repeat (Semua / 1 Lagu / Mati)**, kontrol layar kunci (**Media Session API**), serta ekspor satuan maupun **arsip `.zip` massal** (MP3/WAV).

### 4. Pengalaman Mobile, Mode Landscape & PWA Offline
- **Aplikasi Terpasang (PWA):** dapat dipasang ke Layar Utama Android, iOS, Windows, dan macOS langsung dari menu Pengaturan tanpa Google Play / App Store.
- **Buka Offline / Mode Pesawat:** Service Worker *Network-First* menjaga HTML selalu segar saat online namun tetap memungkinkan aplikasi PWA dibuka penuh saat sinyal mati untuk memutar **Playlist lokal**, membuka **Riwayat tersimpan**, dan mengedit **EQ / Tempo / Potong**.
- **Mode Landscape Kompak HP:** tata letak 2-kolom proporsional untuk layar HP miring agar pengalaman mixing menyerupai desktop.

---

## Keamanan & Privasi Produksi

- **Tanpa SQL & Tanpa Data Pribadi:** tidak menyimpan akun, email, atau password pengguna (`0%` risiko kebocoran kredensial).
- **Perlindungan Endpoint & Anti-Bot Global:** tiket akses Cloud pendek berbasis **HMAC-SHA256 (10 menit)**, validasi `Origin` / `Referer` domain resmi, serta **Global Rate-Limiting di Upstash Redis** menggunakan **hash IP `SHA-256`** (tanpa menyimpan IP mentah).
- **Validasi File Ketat & Kuota Adil:** pemeriksaan *magic bytes* header biner audio asli, batas `50 MB` & durasi `ffprobe <= 12 menit`, isolasi nama file & *path traversal*, pemotongan kuota Cloud hanya setelah file tervalidasi, serta auto-hapus file sumber seketika & pembersihan hasil dalam `30 menit`.
- **Header Keamanan Web Modern:** `Content-Security-Policy` terkunci ke origin resmi, `Strict-Transport-Security` (2 tahun + preload), `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Permissions-Policy`, serta `COOP` / `COEP` untuk akselerasi WASM multi-thread.

---

## Stack Teknologi

| Lapisan | Teknologi |
|---|---|
| **Frontend & PWA** | Next.js 15.5 (App Router, `next/dynamic` Code-Splitting), React 19, TypeScript, Tailwind CSS v4, Network-First PWA Service Worker |
| **Audio & DSP Engine** | Web Audio API, `OfflineAudioContext`, Dedicated MP3 Web Worker (`@breezystack/lamejs`), PKZIP Store Writer |
| **Browser AI (Desktop)** | `onnxruntime-web` (WebGPU FP16 + Dedicated Web Worker WASM Multi-Thread) |
| **Cloud AI (Mobile)** | FastAPI + Meta HTDemucs v4 (`htdemucs_6s`) serverless pada Modal (HMAC-SHA256 Ticket + 2-Phase Rate Limit) |
| **Deployment, Edge & Security** | Vercel + Upstash Redis (Statistik Publik & Global Rate Limiter) |

---

## Menjalankan Secara Lokal

```bash
git clone https://github.com/BenedichtusRW/urainada.git
cd urainada/frontend
npm install
npm run dev
```

Buka `http://localhost:3000` di browser.

---

<div align="center">

Built by [**ben_dev**](https://github.com/BenedichtusRW) · [**urainada.bened.web.id**](https://urainada.bened.web.id) · [**Bantu Biaya VPS via SociaBuzz**](https://sociabuzz.com/benedichtus)

</div>
