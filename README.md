# UraiNada

**UraiNada (Urai Nada)** adalah aplikasi web gratis tanpa login untuk memisahkan vokal dan instrumen musik dengan AI (2, 4, dan 6 track: Vokal, Drum, Bass, Gitar, Piano, dan Instrumen Lainnya) langsung di browser, dilengkapi Studio Equalizer, Potong & Loop Audio, serta **Pemutar Efek Playlist** (*Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, *Konser*).

> **English Summary:** UraiNada is a free, no-login web application for AI vocal and music stem separation (2, 4, and 6 tracks via HTDemucs) and a real-time local playlist audio effects player with single-track and bulk `.zip` MP3/WAV export.

**Live Website:** [https://urainada.bened.web.id](https://urainada.bened.web.id)

---

## Fitur Utama

### 1. Pemisah Vokal & Instrumen AI (2, 4, & 6 Track)
- **2 Track (Karaoke / Acapella):** Suara Penyanyi dan Musik / Instrumen.
- **4 Track (Band):** Vokal, Drum & Perkusi, Bass, dan Instrumen Lainnya.
- **6 Track (Lengkap):** Vokal, Drum, Bass, **Gitar**, **Piano & Keyboard**, dan Instrumen Lainnya.
- **Arsitektur Hybrid Cerdas:**
  - **Laptop / PC:** berjalan 100% lokal di browser memakai ONNX Runtime Web (WebGPU FP16 untuk 2/4 Track & Web Worker WASM Multi-Thread untuk 6 Track) tanpa mengunggah file audio.
  - **HP (Android / iOS):** otomatis memakai Cloud AI ringan agar RAM HP tetap aman tanpa crash, 1x proses bebas ganti 2/4/6 Track, dengan penyimpanan Riwayat lokal permanen (IndexedDB).

### 2. Studio Audio Mixer & Inspektor Efek
- Kontrol **Volume**, **Pan (L-R)**, **Mute**, **Solo**, dan zoom gelombang suara (`1x`, `2x`, `4x`).
- **Equalizer 3-Band** (`120 Hz`, `1 kHz`, `8 kHz`) dengan grafik kurva respons frekuensi, **Hall Reverb**, dan **Dynamics Limiter**.
- **Tempo & Nada (Pitch)**, deteksi otomatis **BPM & Kunci Nada**, **Metronome**, serta **Potong & Loop A-B**.
- Simpan hasil mixdown kustom atau stem dalam format **MP3 (192 kbps)** atau **WAV (16-bit lossless)**.

### 3. Pemutar Efek Playlist (Tanpa Unggah & Tanpa Simpan)
- Pilih **10–100 file audio lokal** (atau satu folder di desktop) dalam format `MP3`, `WAV`, `FLAC`, `OGG`, `M4A`, `AAC`, `OPUS`, dan `WEBM`.
- Streaming lokal hemat RAM langsung dari perangkat dengan efek global real-time: **Slowed + Reverb**, **Nightcore**, **Bass Boost**, **Lo-Fi**, **Konser**, Tempo, Pitch, Reverb, dan 3-Band EQ.
- Mendukung **Shuffle**, **Repeat (Semua / 1 Lagu / Mati)**, kontrol layar kunci (**Media Session API**), serta ekspor lokal **satuan** atau **massal (`.zip`)** dalam format **MP3** atau **WAV**.

---

## Teknologi

- **Frontend:** Next.js 15 (App Router), React 19, TypeScript, Tailwind CSS v4, Web Audio API, ONNX Runtime Web (`onnxruntime-web`), `@breezystack/lamejs`.
- **Cloud Worker (Mobile Fallback):** FastAPI + HTDemucs (`htdemucs_6s`) serverless pada Modal.
- **Hosting & Statistik:** Vercel + Upstash Redis.

---

## Struktur Proyek

```text
frontend/
  public/            # Favicon standar Google (ICO/PNG), manifest, llms.txt
  src/app/           # App Router (page, layout, robots, sitemap, opengraph-image, API routes)
  src/components/    # PlaylistEffectsPlayer, EqPanel, SpectrumVisualizer, TrackWaveformCanvas, SupportFooter
  src/lib/           # audioEngine, playlistEngine, browserAi, demucs6s.worker, localHistory
backend/
  modal_app.py       # Endpoint serverless HTDemucs 6-stem untuk perangkat mobile
```

---

## Menjalankan Secara Lokal

```bash
cd frontend
npm install
npm run dev
```

Buka `http://localhost:3000` di browser.

---

## Pengembang & Dukungan

- **Built by:** [ben_dev](https://github.com/BenedichtusRW)
- **Website:** [https://urainada.bened.web.id](https://urainada.bened.web.id)
- **Dukung Biaya Server AI / VPS:** [https://sociabuzz.com/benedichtus](https://sociabuzz.com/benedichtus)
