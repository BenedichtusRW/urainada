# Panduan Pemakaian Aplikasi Android UraiNada (`Lite` & `Pro`)

**Sistem Operasi:** Android 9.0 (API 28) hingga Android 15 (API 35)  
**Tautan Unduhan Resmi:** https://github.com/BenedichtusRW/urainada/releases  
**Biaya & Akun:** Gratis, tanpa iklan, tanpa login, dan seluruh proses berjalan lokal di HP.

[Kembali ke Indeks Panduan](./PANDUAN.md)

---

## 1. Perbandingan `UraiNada Lite` vs `UraiNada Pro`

Keduanya memiliki ID paket berbeda (`id.web.bened.urainada.lite` dan `id.web.bened.urainada.pro`), sehingga **bisa dipasang berdampingan** di 1 HP tanpa bentrok, atau cukup pilih salah satu sesuai kebutuhan.

| Fitur | UraiNada Lite | UraiNada Pro |
|---|---|---|
| Ukuran Installer `.apk` | Sangat ringan (`~1 MB`) | Lengkap (`~53 MB`, `arm64-v8a`) |
| Browser Musik & Web + Background Play Layar Mati | Ya | Ya |
| TikTok Web Langsung Putar Tanpa Install App | Ya | Ya |
| Saklar Cari `Web` (Google) / `Situs` (Cari Internal) | Ya | Ya |
| Anti-Blokir Bawaan (DoH + SNI Split) & Proxy Kustom | Ya | Ya (terhubung juga ke pengunduh) |
| Efek Audio Real-Time (6 Preset FX, 5 Preset EQ, Smart Match, 3-Band EQ, Reverb, Limiter) | Ya | Ya |
| Jendela Mengambang + Auto-Detect Aplikasi Luar + Gestur Modern | Ya | Ya |
| Kartu Media 5 Tombol di Lock Screen (termasuk Repeat 1 Lagu) | Ya | Ya |
| Bar Pencarian Cepat di Notifikasi Atas | Ya | Ya |
| Mode Desktop (Landscape) 1-Klik | Ya | Ya |
| **Tombol Unduh Mengambang (FAB) & Tab Riwayat Unduhan** | Tidak | **Ya** |
| **Unduh Audio (`MP3 48k–320k`, `M4A`, `OGG`, `WAV`, `FLAC`)** | Tidak | **Ya** |
| **Unduh Video (`MP4`, `MOV`, `MKV`, `WEBM` `144p–1080p HD`)** | Tidak | **Ya** |
| **Render Efek UraiNada (Slowed/Nightcore/EQ) Langsung ke File Unduhan** | Tidak | **Ya** |
| **Detektor Stream HTML5 Web Umum & Auto-Update Mesin `yt-dlp`** | Tidak | **Ya** |

---

## 2. Cara Unduh & Pasang APK

1. Buka halaman [**GitHub Releases UraiNada**](https://github.com/BenedichtusRW/urainada/releases) dari browser HP.
2. Pada rilis bertanda **Latest**, buka bagian **Assets** lalu pilih salah satu:
   - `UraiNada-Lite-vX.Y.Z.apk` (ringan, khusus pemutar & efek), atau
   - `UraiNada-Pro-vX.Y.Z.apk` (lengkap dengan pengunduh Audio/Video).
3. Ketuk file `.apk` yang selesai diunduh.
4. Jika muncul peringatan keamanan Android pertama kali, pilih **Setelan** -> aktifkan **Izinkan dari sumber ini** -> kembali lalu ketuk **Instal**.
5. Saat memperbarui ke versi lebih baru, cukup instal langsung menimpa versi lama (pengaturan & riwayat tetap aman).

---

## 3. Panduan Tab Browser (Putar Lagu Layar Mati, Cari Situs, & Anti-Blokir)

Tab **Browser** adalah tempat utama untuk memutar musik dan video dengan **100% efek lengkap** (termasuk Slowed Reverb, Nightcore, dan Tempo) dan tetap menyala walau layar HP dimatikan atau pindah ke aplikasi lain.

### A. Pintasan Situs & Pencarian `Web` / `Situs`
- Ketuk chip situs cepat di bawah kolom alamat (`YT Music`, `YouTube`, `SoundCloud`, `TikTok`, `UraiNada Web`) — situs yang sedang aktif otomatis disorot warna aksen.
- **Saklar `Web` / `Situs`** di ujung kiri kolom alamat:
  - **`Web`:** mengetik kata kunci apa pun langsung mencari lewat **Google** (atau membuka situs jika berupa alamat domain/URL).
  - **`Situs`:** langsung mencari **di dalam situs yang sedang dibuka** (pencarian internal YouTube Music, YouTube, TikTok, SoundCloud, atau Instagram).
- Gunakan tombol **Tempel** untuk langsung membuka link yang disalin dari aplikasi lain, atau gunakan menu **Bagikan (Share)** dari aplikasi YouTube/browser lain lalu pilih **UraiNada**.

### B. Pemutaran Latar Belakang (Background Play) & TikTok Web
- Putar lagu di YouTube, YT Music, SoundCloud, atau situs lain -> tekan tombol Home atau matikan layar HP -> audio tetap berjalan normal di latar belakang.
- Membuka link atau situs **TikTok** di Browser UraiNada otomatis menggunakan tampilan pemutar web dan memblokir lemparan paksa ke Play Store, sehingga video langsung bisa diputar (dan diunduh di versi Pro) tanpa perlu menginstal aplikasi TikTok.

### C. Blokir Iklan (AdBlock) & Anti-Blokir / Proxy Kustom
- **Blokir Iklan 3 Lapis (Otomatis Aktif):** menyaring iklan video/banner YouTube, YouTube Music, dan situs umum secara lokal tanpa login (termasuk auto-tutup popup *"Masih menonton?"*). Bisa dinyalakan/dimatikan kapan saja di **Setelan -> Jaringan & Blokir Iklan**.
- **Anti-Blokir & Proxy:** ketuk tombol ikon perisai/jaringan di bilah atas Browser untuk memilih 3 mode koneksi:
1. **Normal:** koneksi internet langsung bawaan HP.
2. **Bawaan Aplikasi (Anti-Blokir):** mengaktifkan DNS-over-HTTPS (DoH) + pemecah SNI lokal di dalam aplikasi untuk menembus pemblokiran situs tanpa install VPN luar.
3. **Proxy Sendiri:** masukkan alamat `HTTP` atau `SOCKS5` proxy pribadi jika ingin jalur kustom.

---

## 4. Panduan Tab Efek Audio & Smart Match Preset

Semua efek di tab **Efek** (dan di Jendela Mengambang) bekerja secara real-time:

- **6 Preset FX:** `Normal`, `Slowed Reverb`, `Nightcore`, `Bass Boost`, `Lo-Fi`, `Konser`.
- **5 Preset EQ:** `Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`.
- **Smart Match (Preset FX & EQ Menyala Bareng):** lu bisa memadukan **Preset FX** dengan **Preset EQ** sekaligus — misalnya klik **`Slowed Reverb`** lalu pilih **`Vokal Jernih`**, keduanya tetap aktif dan menyala bersamaan. Jika slider Tempo/Bass/Mid/Treble/Reverb digeser manual, indikator preset otomatis mendeteksi dan menyorot profil terdekat yang cocok.
- **Kontrol Detail:**
  - **Tempo / Kecepatan** (`0.50x–1.50x`), **Geser Nada / Pitch** (`-6` s.d. `+6 st`), dan saklar **Nada Ikut Tempo**.
  - **EQ 3-Band** (`Bass`, `Mid`, `Treble`) dengan grafik kurva live, **Reverb / Ruang 3D**, **Volume Boost**, dan **Limiter**.
  - Tombol **Asli:** tekan untuk membandingkan suara asli vs suara berefek dalam 1 ketukan.
  - Tombol **Reset:** mengembalikan seluruh slider ke posisi netral.

---

## 5. Panduan Jendela Mengambang (`Mengambang`)

Ketuk tombol **Mengambang** di kanan atas aplikasi untuk memunculkan panel efek mini di atas aplikasi lain.

### A. Izin Pertama Kali
Saat pertama kali diaktifkan, akan muncul 1 dialog singkat **Info Jendela Mengambang** (cukup 1x saja) sekaligus mengarahkan ke izin **Tampilkan di atas aplikasi lain** jika belum aktif.

### B. Auto-Detect Aplikasi Luar vs Browser UraiNada
Jendela Mengambang otomatis mengenali dari mana lagu sedang diputar:
- **Saat lagu diputar dari Browser UraiNada** *(meski layar sedang membuka WA/Game)*:
  Seluruh fitur **100% AKTIF penuh** (`Slowed Reverb`, `Nightcore`, `Lo-Fi`, `Tempo`, `Pitch`, `Nada Ikut Tempo`, `EQ`, `Bass Boost`, `Konser`, `Reverb`, `Volume`, `Limiter`).
- **Saat memutar dari aplikasi native luar** *(Spotify, YouTube Play Store, TikTok, Pemutar MP3)* dan Browser UraiNada sedang tidak memutar:
  - **Tetap AKTIF:** `Normal`, `Bass Boost`, `Konser`, `EQ 3-Band` + `5 Preset EQ`, `Reverb / Ruang 3D`, `Volume`, `Limiter`, `Asli`.
  - **Otomatis NONAKTIF (redup & terkunci):** `Slowed Reverb`, `Nightcore`, `Lo-Fi`, `Tempo`, `Pitch`, dan `Nada Ikut Tempo` (karena sistem Android mengunci kecepatan putar aplikasi pihak ketiga).

### C. Gestur Praktis Jendela Mengambang
- **Lipat ke ikon bulat:** ketuk ikon **`-`** di pojok panel, **atau cukup ketuk area layar mana saja di luar panel**.
- **Pindah posisi:** seret ikon bulat ke sisi kiri/kanan layar sesuai kenyamanan; ikon otomatis memudar (`55%`) setelah 3 detik diam agar tidak mengganggu pandangan.
- **Tutup layanan mengambang:** seret ikon bulat ke lingkaran merah **`×`** di bagian bawah tengah layar.

---

## 6. Kartu Media Lock Screen & Bar Pencarian Cepat Notifikasi

### A. Kartu Media 5 Tombol (Notifikasi Atas & Lock Screen)
Begitu lagu/video diputar di Browser UraiNada, kartu pemutar native otomatis tampil di panel notifikasi maupun **Layar Kunci (Lock Screen)** dengan:
- **Thumbnail**, **Judul Lagu/Video**, dan **Nama Channel / Artis / `@username`** (otomatis terdeteksi di YouTube, YT Music, Spotify Web, TikTok, SoundCloud, dll.).
- **Seekbar interaktif** yang bisa digeser langsung.
- **5 Tombol Kontrol:**
  1. **Efek ON/OFF** (kiri) — nyalakan/matikan efek audio langsung tanpa buka HP.
  2. **Sebelumnya (`Prev`)**.
  3. **Putar / Jeda (`Play / Pause`)**.
  4. **Berikutnya (`Next`)**.
  5. **Repeat 1 Lagu** (kanan) — mengulang lagu yang sama terus-menerus (`el.loop = true`).

### B. Bar Pencarian Cepat di Notifikasi Atas
Fitur opsional untuk langsung mencari lagu atau situs dari panel notifikasi (otomatis **tersembunyi di Lock Screen** demi privasi):
1. Buka **Setelan** (ikon roda gigi di kanan atas) -> bagian **Pemutaran & Notifikasi**.
2. Aktifkan saklar **Bar Pencarian Cepat di Notifikasi**.
   - Jika izin notifikasi HP masih nonaktif, aplikasi otomatis menampilkan permintaan izin atau membuka halaman **Notifikasi Aplikasi** di setelan HP; begitu diizinkan dan kembali ke UraiNada, bar pencarian langsung aktif otomatis.
3. Tarik panel notifikasi -> label bar otomatis menyesuaikan situs yang sedang aktif (*"Cari lagu di YT Music..."*, *"Cari di YouTube..."*, atau *"Cari di Google atau situs..."*). Ketuk bar untuk membuka **kotak cari melayang transparan** di atas aplikasi lain: pilih **`Putar Teratas`** untuk langsung mengganti lagu di latar belakang tanpa keluar dari WA/Beranda, **`Lihat Daftar`** untuk membuka hasil di Browser, atau ketuk **`×`** di kanan bar untuk menutupnya.

---

## 7. Mode Desktop (Landscape) & Setelan

Buka ikon **Setelan** (roda gigi kanan atas) untuk mengakses:
- **Mode Desktop (Landscape):** 1 saklar terpadu untuk memutar layar ke mode mendatar 2-kolom ala Studio + memuat tampilan situs versi PC. Untuk kembali ke mode HP tegak tanpa buka Setelan lagi, cukup ketuk tombol **`Mode HP ×`** di pojok bar atas.
- **Tema Warna:** pilih langsung antara `Studio Emas`, `Prisma Indigo`, atau `Resonansi Teal`.
- **Pemutaran & Notifikasi:** saklar `Bar Pencarian Cepat di Notifikasi`.
- **Penyimpanan:** tombol **Bersihkan Cache Browser** untuk mengosongkan memori cache kapan saja.
- **Khusus Pro — Mesin Unduh Lokal:** pembaruan mesin `yt-dlp` (`Stable` / `Nightly`) apabila YouTube mengubah sistem enkripsi (aplikasi juga otomatis mengecek pembaruan senyap tiap 72 jam).

---

## 8. Khusus `UraiNada Pro`: Cara Unduh Audio & Video

1. **Dari Tab Browser:** buka video atau lagu di YouTube, YT Music, TikTok, SoundCloud, atau situs web lain -> ketuk tombol bulat **Unduh (FAB)** di pojok kanan bawah layar.
   *(Atau tempel link secara manual di tab **Unduhan** lalu ketuk **Analisa & Unduh**.)*
2. Tunggu analisa selesai — aplikasi menampilkan judul, durasi, serta perkiraan ukuran file (MB).
3. Pilih tab **Audio** atau **Video** *(pada situs khusus audio seperti SoundCloud, tab Video otomatis disembunyikan)*:
   - **Audio:** pilih format (`MP3`, `M4A`, `OGG`, `WAV`, `FLAC`) dan bitrate (`48k`, `128k`, `192k`, `256k`, `320k`).
   - **Video:** pilih format (`MP4`, `MOV`, `MKV`, `WEBM`) dan resolusi (`144p`, `360p`, `480p`, `720p HD`, `1080p HD`).
4. Pilih mode suara hasil unduhan:
   - **`Original (Asli)`:** unduhan cepat dengan audio asli tanpa diubah.
   - **`Pakai Efek UraiNada`:** merender setelan efek yang sedang aktif (Slowed Reverb, Nightcore, Bass Boost, EQ, Reverb) permanen ke dalam file hasil unduhan.
5. Ketuk **Mulai Unduh**. Progres tampil langsung, dan file tersimpan permanen di folder HP **`Download/UraiNada`** serta tercatat di tab **Unduhan** (Riwayat).

---

## 9. Pertanyaan Umum (FAQ)

- **Muncul notifikasi bertuliskan *"UraiNada menampilkan di atas aplikasi lain — Jika Anda tidak ingin..."* dengan ikon roda gigi. Apa itu?**
  Itu adalah notifikasi keamanan bawaan **Sistem Android** (bukan buatan UraiNada) yang selalu muncul saat fitur Jendela Mengambang aktif. Cara menghilangkannya: matikan **Mengambang** saat tidak dipakai (geser bola ke `×`), atau tekan tahan notifikasi tersebut -> nonaktifkan kategori *Tampilkan di atas aplikasi lain* milik *Sistem Android*.
- **Kenapa saat buka Spotify Play Store, tombol Slowed Reverb & Tempo di Jendela Mengambang tidak bisa diklik?**
  OS Android mengunci kontrol kecepatan putar aplikasi pihak ketiga. Putar lagu lewat **Browser bawaan UraiNada** agar 100% fitur Slowed Reverb, Nightcore, Tempo, dan Pitch aktif penuh.
- **Di UraiNada Pro, unduhan YouTube gagal karena error `403` atau perubahan dari YouTube?**
  Buka **Setelan** -> ketuk **Update Nightly** pada bagian Mesin Unduh, tunggu beberapa detik hingga selesai, lalu ulangi unduhan.
