# Panduan Pemakaian Ekstensi UraiNada FX (Browser PC / Laptop)

**Versi Saat Ini:** `v1.1.1` (Manifest V3)  
**Browser Didukung:** Google Chrome, Brave, Microsoft Edge, Opera, Vivaldi (semua browser berbasis Chromium di Windows, macOS, dan Linux).  
**Biaya & Privasi:** 100% lokal lewat Web Audio API — **Rp 0 kuota, tanpa login, dan tanpa API key**.

[Kembali ke Indeks Panduan](./PANDUAN.md)

---

## 1. Cara Pasang Ekstensi (Mode Developer — 10 Detik)

1. Unduh atau clone repositori **UraiNada**, lalu pastikan folder `extension/` tersedia di komputer lu.
2. Buka halaman ekstensi di browser:
   - **Chrome:** ketik `chrome://extensions` di kolom alamat.
   - **Brave:** ketik `brave://extensions`.
   - **Edge:** ketik `edge://extensions`.
   - **Opera:** ketik `opera://extensions`.
3. Nyalakan saklar **Developer mode** (*Mode Pengembang*) di pojok kanan atas.
4. Klik tombol **Load unpacked** (*Muat yang belum dipaketkan*).
5. Arahkan dan pilih folder `extension/` -> klik **Select Folder**.
6. Klik ikon puzzle (Extensions) di pojok kanan atas browser, lalu **Pin (Sematkan)** ikon **UraiNada FX** agar selalu mudah diakses dari toolbar.

> **Catatan:** Jangan hapus atau memindahkan folder `extension/` setelah dipasang, karena browser membaca file ekstensi langsung dari folder tersebut.

---

## 2. Cara Menggunakan di YouTube, YT Music, SoundCloud, & Spotify Web

1. Buka tab situs musik/video lalu **putar dulu lagunya** (minimal audio sudah berjalan).
2. Klik ikon **UraiNada FX** di toolbar kanan atas browser.
3. Klik tombol power di kanan atas popup hingga berubah menjadi **Aktif**.
4. Pilih **Preset Cepat** atau geser slider efek — suara langsung berubah secara real-time tanpa jeda.

### Dua Jalur Mesin Otomatis di UraiNada FX
Ekstensi otomatis memilih mesin terbaik sesuai situs yang dibuka:

| Jenis Situs | Contoh Situs | Jalur Mesin | Fitur yang Aktif |
|---|---|---|---|
| **Auto-Attach Langsung** | YouTube, YouTube Music, SoundCloud | Injeksi langsung ke elemen `<audio>` / `<video>` tab (tetap nyala walau ganti lagu di playlist) | **100% Penuh:** Slowed Reverb, Nightcore, Lo-Fi, Tempo (`0.50x–1.50x`), Pitch (`-6` s.d. `+6 st`), Nada Terkunci, Reverb, EQ 3-Band, Bass Boost, Konser, Limiter, Volume |
| **Tab Lain / DRM Ketat** | Spotify Web (`open.spotify.com`), TikTok Web, Twitch, web streaming lainnya | Mode `tabCapture` + Offscreen DSP otomatis saat ekstensi diklik di tab aktif | **DSP Penuh:** EQ 3-Band, 5 Preset EQ, Bass Boost, Konser, Reverb, Limiter, Volume Output (`0%–150%`). *(Tempo/Pitch mengikuti batasan pemutar situs)* |

---

## 3. Penjelasan Kontrol di Popup UraiNada FX

### A. Header
- **Indikator Status (titik warna + teks):** menampilkan apakah ekstensi sudah terhubung ke audio tab aktif.
- **3 Titik Tema Warna:** ganti tampilan popup langsung antara `Studio Emas`, `Prisma Indigo`, dan `Resonansi Teal`.
- **Tombol Power (`Mati` / `Aktif`):** menyalakan atau mematikan seluruh efek sekaligus (bypass bersih).

### B. Preset Cepat
Klik 1x untuk menerapkan kombinasi efek instan (tekan **Reset** kapan saja untuk kembali normal):
- **Normal:** pengaturan standar bersih (`1.00x`, EQ datar).
- **Slowed Reverb:** tempo `0.86x`, nada ikut berat, bass `+4 dB`, reverb `52%`.
- **Nightcore:** tempo `1.20x`, nada naik, treble `+3 dB`, reverb `10%`.
- **Bass Boost:** bass `+11 dB` dengan Limiter aktif agar tidak pecah.
- **Lo-Fi:** tempo `0.93x`, treble dikurangi (`-8 dB`), reverb `36%` bernuansa hangat/vintage.
- **Konser:** reverb luas `68%` + dorongan bass & treble untuk nuansa panggung.

### C. Tempo, Pitch, & Reverb
- **Saklar `Nada Terkunci` / `Nada Ikut Tempo`:**
  - **Terkunci (`KUNCI`):** mengubah kecepatan lagu tanpa mengubah tinggi suara penyanyi.
  - **Ikut Tempo:** semakin pelan suara makin berat (gaya *Slowed*), semakin cepat makin tinggi (gaya *Nightcore*).
- **Tempo / Kecepatan:** `0.50x` sampai `1.50x`.
- **Geser Nada (Pitch):** `-6` sampai `+6` semitone.
- **Reverb / Gema Ruangan:** `0%` sampai `85%`.

### D. Equalizer 3-Band, Limiter, & Volume
- **5 Preset EQ Cepat:** `Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`.
- **Kurva EQ Live + Slider:** atur `Bass (120 Hz)`, `Mid (1 kHz)`, dan `Treble (8 kHz)` dari `-12 dB` hingga `+12 dB`.
- **Limiter Aktif:** sangat disarankan tetap menyala saat memakai `Bass Boost` atau volume di atas `100%` agar speaker/headset tidak sember.
- **Volume Output:** dorong volume hingga `150%` untuk video yang suaranya terlalu pelan.

---

## 4. Pemecahan Masalah Singkat

- **Popup menampilkan "Belum ada audio terdeteksi":** pastikan video/lagu di tab tersebut sudah ditekan **Play** terlebih dulu, lalu refresh tab 1x jika halaman sudah terbuka sebelum ekstensi dipasang.
- **Tidak bisa aktif di halaman `chrome://...` atau Chrome Web Store:** browser Chromium memblokir seluruh ekstensi berjalan di halaman internal sistem browser. Buka situs musik/video biasa.
- **Suara agak pecah saat Bass dimaksimalkan:** pastikan tombol **Limiter Aktif** menyala dan turunkan **Volume Output** ke `100%`.
