<div align="center">

<a href="https://urainada.bened.web.id">
  <img src="./docs/banner.png" alt="UraiNada — Pemisah Vokal & Musik AI Kualitas Studio di Browser" width="100%" />
</a>

<br />
<br />

<a href="https://urainada.bened.web.id">
  <img src="https://img.shields.io/badge/Buka_Aplikasi-urainada.bened.web.id-df4a26?style=for-the-badge&logo=vercel&logoColor=white" alt="Live Demo UraiNada" />
</a>
<a href="https://sociabuzz.com/benedichtus">
  <img src="https://img.shields.io/badge/Dukung_Server_AI-SociaBuzz-181816?style=for-the-badge&logo=buymeacoffee&logoColor=white" alt="Dukung Server AI / VPS" />
</a>

<br />

![Next.js 15](https://img.shields.io/badge/Next.js-15-000000?style=flat-square&logo=nextdotjs&logoColor=white)
![React 19](https://img.shields.io/badge/React-19-149eca?style=flat-square&logo=react&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-5-3178c6?style=flat-square&logo=typescript&logoColor=white)
![ONNX Runtime Web](https://img.shields.io/badge/ONNX_WebGPU_%2F_WASM-HTDemucs_6s-df4a26?style=flat-square)
![License / Access](https://img.shields.io/badge/Gratis-Tanpa_Login-10b981?style=flat-square)

</div>

---

**UraiNada (Urai Nada)** adalah aplikasi web gratis tanpa login untuk memisahkan vokal dan instrumen musik dengan **AI HTDemucs (2, 4, dan 6 Track: Vokal, Drum, Bass, Gitar, Piano, dan Lainnya)** langsung di browser, dilengkapi **Studio Audio Mixer** serta **Pemutar Efek Playlist** (*Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, *Konser*, Equalizer visual, dan ekspor satuan maupun massal `.zip`).

> **English Summary:** UraiNada is a free, no-login studio web application for AI vocal and music stem separation (2, 4, and 6 tracks powered by HTDemucs) and a real-time local playlist audio effects player with single-track and bulk `.zip` MP3/WAV export.

---

## Ringkasan 3 Mode Utama

| Mode | Fungsi Utama | Jalur Proses | Biaya & Privasi |
|---|---|---|---|
| **Mudah** | Pemisahan cepat 2 / 4 / 6 Track, preset Karaoke / Vokal / Drum & Bass, unduh MP3/WAV | Hybrid (Lokal di Laptop, Cloud AI di HP) | Gratis, tanpa login |
| **Studio** | Mixer multi-track penuh, Volume/Pan/Mute/Solo, Kurva EQ 3-Band, Reverb, Limiter, Tempo & Pitch, Deteksi BPM/Nada, Metronome, Potong & Loop A-B | 100% Web Audio API lokal untuk seluruh efek | Gratis, file lokal tidak diunggah saat edit efek |
| **Playlist** | Putar 10–100 file audio lokal sekaligus dengan *Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, *Konser*, Kurva EQ, Limiter, serta unduh satuan & bulk `.zip` | 100% Streaming Web Audio API di perangkat | 0% upload, 0% penyimpanan server, hemat RAM HP |

---

## Arsitektur Hybrid Cerdas

```mermaid
flowchart LR
  U["Pengguna (Browser)"] --> D{"Jenis Perangkat & Fitur"}
  D -->|"Laptop / PC · Pisah AI"| B["AI Lokal di Browser (ONNX Runtime Web)"]
  B --> B1["2 & 4 Track: WebGPU FP16 (~88 MB)"]
  B --> B2["6 Track (Gitar & Piano): Web Worker WASM (~130 MB)"]
  D -->|"HP Android / iOS · Pisah AI"| C["Cloud AI Serverless (Modal + HTDemucs 6s)"]
  C --> C1["1x Proses -> Bebas Ganti 2 / 4 / 6 Track"]
  C1 --> C2["Riwayat MP3 Permanen (IndexedDB)"]
  D -->|"Tab Playlist · Semua Perangkat"| P["Streaming DSP Lokal (~5 MB RAM)"]
  P --> P1["Slowed + Reverb · Nightcore · EQ · Limiter"]
  P1 --> P2["Ekspor Satuan MP3/WAV & Bulk .zip"]
```

---

## Fitur Lengkap

### 1. Pemisah Vokal & Instrumen AI (2, 4, & 6 Track)
- **2 Track (Karaoke / Acapella):** Suara Penyanyi dan Musik / Instrumen.
- **4 Track (Band):** Vokal, Drum & Perkusi, Bass, dan Instrumen Lainnya.
- **6 Track (Lengkap):** Vokal, Drum, Bass, **Gitar**, **Piano & Keyboard**, dan Instrumen Lainnya.
- **Tanpa Kehilangan Hasil:** Riwayat pemisahan tersimpan permanen di penyimpanan browser (`IndexedDB`) sehingga lagu bisa diputar ulang instan tanpa memisahkan ulang.

### 2. Studio Audio Mixer & Inspektor Efek
- **Gelombang Suara Interaktif:** Zoom `1x`, `2x`, `4x`, seek instan, serta indikator meteran stereo L/R dan spektrum FFT live.
- **Equalizer & Efek:** Kurva respons frekuensi 3-Band (`120 Hz`, `1 kHz`, `8 kHz`), preset cepat (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`), Hall Reverb, dan Penjaga Volume (`DynamicsCompressor` Limiter).
- **Tempo, Nada & Potong:** Pengaturan kecepatan dan geser nada (`Pitch`), deteksi otomatis BPM & kunci nada, Metronome, serta pemotong audio (`Loop A-B`) dengan ekspor **MP3 (192 kbps)** atau **WAV (16-bit lossless)**.

### 3. Pemutar Efek Playlist (Zero Upload & Zero Storage)
- Mendukung input `MP3`, `WAV`, `FLAC`, `OGG`, `M4A`, `AAC`, `OPUS`, dan `WEBM` (pilih banyak file atau satu folder di desktop).
- Kontrol lengkap: **Putar/Jeda**, **Prev/Next**, **Auto-Next**, **Shuffle**, **Repeat (Semua / 1 Lagu / Mati)**, dan kontrol layar kunci (**Media Session API**).
- Ekspor lokal hasil efek **satu per satu** maupun **semua lagu sekaligus (`.zip`)** dalam format **MP3** atau **WAV**.

---

## Stack Teknologi

| Lapisan | Teknologi |
|---|---|
| **Frontend & UI** | Next.js 15 (App Router), React 19, TypeScript, Tailwind CSS v4, Lucide Icons |
| **Audio & DSP Engine** | Web Audio API, `OfflineAudioContext`, `@breezystack/lamejs`, PKZIP Store Writer |
| **Browser AI (Desktop)** | `onnxruntime-web` (WebGPU FP16 + Dedicated Web Worker WASM Multi-Thread) |
| **Cloud AI (Mobile)** | FastAPI + HTDemucs (`htdemucs_6s`) serverless pada Modal (HMAC Ticket + Rate Limit) |
| **Deployment & Analytics** | Vercel + Upstash Redis |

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

Built by [**ben_dev**](https://github.com/BenedichtusRW) · [**urainada.bened.web.id**](https://urainada.bened.web.id) · [**Dukung Server AI / VPS via SociaBuzz**](https://sociabuzz.com/benedichtus)

</div>
