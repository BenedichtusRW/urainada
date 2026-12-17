# Panduan Pemakaian Website & PWA UraiNada

**Alamat Resmi:** https://urainada.bened.web.id  
**Syarat:** Browser modern (Chrome, Edge, Brave, Safari, Firefox) — **gratis dan tanpa login**.

Website UraiNada memiliki **3 mode utama** (`Mudah`, `Studio`, dan `Playlist`) serta dapat dipasang sebagai aplikasi **PWA** agar tetap bisa dibuka saat **offline / mode pesawat**.

[Kembali ke Indeks Panduan](./PANDUAN.md)

---

## 1. Mode Mudah (Pemisah Vokal & Instrumen AI Cepat)

Cocok jika hanya ingin memisahkan vokal/karaoke atau memecah instrumen lagu secara instan.

1. Buka tab **Mudah** di halaman utama `urainada.bened.web.id`.
2. Pilih jumlah pecahan track:
   - **2 Track:** Vokal + Musik/Instrumen (Karaoke / Acapella).
   - **4 Track:** Vokal, Drum, Bass, dan Instrumen Lainnya.
   - **6 Track:** Vokal, Drum, Bass, **Gitar**, **Piano**, dan Instrumen Lainnya.
3. Unggah file audio (`MP3`, `WAV`, `FLAC`, `M4A`, `OGG`, dll., maks. 50 MB / 12 menit).
   - **Di Laptop/PC:** AI berjalan lokal langsung di browser (WebGPU/WASM).
   - **Di HP:** Diproses otomatis oleh Cloud AI tanpa membebani RAM HP.
4. Setelah selesai, pilih preset cepat (**Karaoke**, **Vokal Saja**, **Drum & Bass**, dll.) lalu klik **Unduh MP3 / WAV**.
5. Hasil pemisahan otomatis tersimpan di **Riwayat** perangkat (maks. 5 proyek terakhir) sehingga bisa dibuka ulang tanpa memproses dari awal.

---

## 2. Mode Studio (Mixer Multi-Track, Efek, & Potong Pro)

Cocok untuk mengatur ulang volume tiap instrumen, menyetel EQ/Reverb/Tempo, dan memotong bagian lagu secara presisi.

### A. Mengatur Mixer Tiap Track
- Setiap track (Vokal, Drum, Bass, Gitar, Piano, Lainnya) punya kontrol mandiri:
  - **Volume** dan **Pan (Kiri/Kanan)**.
  - **Mute (`M`):** membisukan track tersebut.
  - **Solo (`S`):** hanya mendengarkan track tersebut.
- Gunakan zoom gelombang suara (`1x`, `2x`, `4x`) untuk melihat detail ketukan secara akurat.

### B. Equalizer, Reverb, Tempo, & Pitch
- **Equalizer 3-Band (`120 Hz`, `1 kHz`, `8 kHz`):** geser slider Bass, Mid, Treble atau pilih 5 preset cepat (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`).
- **Hall Reverb:** menambah gema ruang akustik.
- **Limiter (Penjaga Volume):** menjaga suara tetap kencang tanpa pecah/clipping.
- **Tempo & Pitch + Metronome:** ubah kecepatan putar, geser tinggi nada (semitone), serta lihat estimasi BPM/Nada.

### C. Potong Lagu (Mode Semua Track & Mode Pro Per Track)
- **Semua Track:** geser pin **A (awal)** dan **B (akhir)** langsung pada gelombang suara (atau pakai tombol `-0.5s` / `+0.5s` dan shortcut keyboard `[` / `]`), lalu uji dengan **Putar A-B**.
- **Per Track (Mode Pro):** atur waktu masuk (`A`), berhenti (`B`), atau **heningkan bagian tengah tertentu** secara terpisah pada masing-masing track (misalnya mematikan vokal hanya di bagian reff).

### D. Undo / Redo, Auto-Save Draft, & Ekspor
- **Undo / Redo hingga 40 langkah:** tekan `Ctrl+Z` (Undo) atau `Ctrl+Y` / `Ctrl+Shift+Z` (Redo) atau klik tombol di toolbar.
- **Auto-Save Draft:** seluruh perubahan mixer, potongan, EQ, dan Tempo tersimpan otomatis di browser per lagu.
- **Unduh Hasil:** pilih format **MP3** atau **WAV** (di browser Chromium desktop tersedia *Simpan Cepat* untuk memilih folder tujuan sebelum render).

---

## 3. Mode Playlist (Pemutar Efek Lagu Lokal — 0% Upload Server)

Cocok untuk mendengarkan koleksi lagu di HP/Laptop dengan efek *Slowed + Reverb*, *Nightcore*, *Bass Boost*, *Lo-Fi*, atau *Konser* tanpa menghabiskan kuota internet.

1. Pindah ke tab **Playlist** (atau buka langsung `urainada.bened.web.id/slowed-reverb`).
2. Tambahkan **1 file, banyak file sekaligus, atau 1 folder audio** (`MP3`, `WAV`, `FLAC`, `OGG`, `M4A`, `AAC`, `OPUS`, `WEBM`).
3. Pilih preset efek atau atur slider **Tempo**, **Pitch**, **Reverb**, **EQ 3-Band**, dan **Limiter** secara live saat lagu berputar.
4. Kontrol pemutaran mendukung **Auto-Next**, **Shuffle**, **Repeat (Semua / 1 Lagu / Mati)**, serta kontrol dari **Layar Kunci** perangkat.
5. **Cache Tahan Refresh (24 Jam):** antrean lagu dan setelan efek disimpan sementara secara lokal di perangkat (maks. 60 MB / 15 lagu di HP, 150 MB / 35 lagu di PC) dan otomatis dibersihkan setelah 24 jam.
6. **Ekspor Lagu Berefek:**
   - Unduh **satuan** (MP3/WAV) untuk lagu yang sedang diputar.
   - Unduh **massal `.zip`** untuk merender seluruh playlist beserta efeknya dalam sekali klik.

---

## 4. Tampilan, Tema Warna, & Memasang Sebagai Aplikasi (PWA Offline)

### Ganti Tema Warna & Mode Gelap/Terang
Buka menu **Pengaturan** (ikon roda gigi) di kanan atas untuk memilih:
- **Mode Tampilan:** Gelap (default arang netral hemat mata/OLED) atau Terang.
- **3 Tema Aksen:** `Studio Emas`, `Prisma Indigo`, atau `Resonansi Teal`.

### Pasang ke Layar Utama (PWA Offline)
1. Buka **Pengaturan** -> klik **Pasang Aplikasi (PWA)** (atau pilih *Tambahkan ke Layar Utama* / *Install App* dari menu browser).
2. Setelah terpasang, ikon **UraiNada** muncul di layar utama HP atau desktop seperti aplikasi biasa.
3. **Saat offline / mode pesawat:** aplikasi tetap bisa dibuka untuk memutar **Playlist lokal**, membuka proyek di **Riwayat**, serta mengedit **EQ / Tempo / Potong**. (Hanya pemisahan lagu baru lewat Cloud AI di HP yang butuh koneksi internet.)

---

## 5. Pintasan Keyboard Cepat (PC / Laptop)

| Tombol | Fungsi |
|---|---|
| `Spasi` | Putar / Jeda audio |
| `Ctrl + Z` | Undo (hingga 40 langkah di Studio) |
| `Ctrl + Y` / `Ctrl + Shift + Z` | Redo |
| `[` / `]` | Tetapkan titik potong `A` / `B` di posisi kursor saat ini |
