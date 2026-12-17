# UraiNada Android (`Lite` & `Pro`)

Aplikasi Android Native Kotlin (`minSdk 28` / Android 9+, `targetSdk 35` / Android 15) dengan animasi splash screen kinetik native (`U -> n`), navigasi hybrid adaptif, efek audio real-time + Smart Match Preset & EQ, Jendela Mengambang dengan Auto-Detect aplikasi luar, Kartu Media 5 Tombol di Lock Screen, Bar Pencarian Cepat di notifikasi, pemutaran latar belakang YouTube/YT Music/TikTok Web, Anti-Blokir bawaan, dan pengunduh Audio/Video adaptif lokal (`Rp 0` server).

**Panduan Pemakaian Lengkap:** [docs/PANDUAN-ANDROID.md](../docs/PANDUAN-ANDROID.md) · [Indeks Semua Panduan](../docs/PANDUAN.md)

## Dua Edisi (Gradle Product Flavors)

1. **`UraiNada Lite`** (`id.web.bened.urainada.lite`, `~1 MB`)
   - **Kartu Media Native 5 Tombol di Notifikasi & Lock Screen (`MediaSessionCompat` + `MediaStyle`):** menampilkan Thumbnail, Judul, Channel/Artis/`@username`, Seekbar berjalan, serta 5 tombol (`Efek ON/OFF`, `Prev`, `Play/Pause`, `Next`, `Repeat 1 Lagu`).
   - **Bar Pencarian Cepat di Notifikasi Atas (`VISIBILITY_SECRET`):** tersembunyi di Lock Screen, 1 baris ringkas anti-crash (ketuk langsung buka kolom pencarian + keyboard siap ketik), dengan saklar ON/OFF di `Setelan -> Pemutaran & Notifikasi`.
   - **Jendela Mengambang (`SYSTEM_ALERT_WINDOW`) + Auto-Detect & Gestur Modern:** otomatis menonaktifkan `Slowed Reverb`/`Nightcore`/`Lo-Fi`/`Tempo`/`Pitch` saat memakai aplikasi native luar (Spotify/YouTube Play Store/TikTok) sambil mempertahankan EQ/Bass Boost/Konser/Reverb/Limiter tetap aktif; mendukung Tap Luar untuk lipat ke bola, geser ke zona `×` merah bawah untuk tutup, dan auto-fade 3 detik.
   - **Browser Web & Musik Bawaan:** Background Play layar mati, TikTok Web langsung putar tanpa install app, saklar pencarian **`Web` / `Situs`** (pencarian internal YouTube/YT Music/TikTok/SoundCloud/Instagram), tombol `Tempel` 1-klik, dukungan Android Share (`ACTION_SEND`), serta **Saklar `Anti-Blokir` (`DoH` + `TLS SNI Split` lokal `127.0.0.1`) & `Proxy Kustom` (`HTTP/SOCKS5`)**.
   - **Kontrol Efek Real-Time + Smart Match:** 6 Preset FX + 5 Preset EQ bisa menyala bersamaan, EQ 3-Band + Kurva Live, Virtualizer 3D / Reverb, Limiter, Volume, dan **Mode Desktop (Landscape)** 1-klik (`Mode HP ×`).

2. **`UraiNada Pro`** (`id.web.bened.urainada.pro`, `arm64-v8a`)
   - Seluruh fitur **UraiNada Lite** (dengan `Anti-Blokir` / `Proxy Kustom` otomatis tersambung ke Browser & mesin unduh `yt-dlp`).
   - **Tombol Unduh Mengambang (FAB)** di sudut kanan bawah Browser + tab **Unduhan** khusus riwayat file tersimpan.
   - Unduh **Audio** (`MP3 48k/128k/192k/256k/320k`, `M4A`, `OGG`, `WAV`, `FLAC`) & **Video** (`MP4`, `MOV`, `MKV`, `WEBM` `144p`–`1080p HD`) dengan perkiraan MB + mode **`Original (Asli)`** atau **`Pakai Efek UraiNada`** (tab Video otomatis sembunyi pada situs audio-only seperti SoundCloud).
   - **Detektor Stream HTML5 Web Umum** (`<video>` / `<audio>` / `.m3u8` / `.mp4` / `.mp3`), proteksi anti-403 YouTube (`QuickJS EJS` + `--force-ipv4`), penyimpanan otomatis ke `Download/UraiNada`, dan pembaruan **`yt-dlp`** (`Stable` & `Nightly`) di **Setelan** (plus auto-update senyap 72 jam).

## Cloud Build (0 MB SDK Lokal)

Setiap push ke `main` pada folder `android-app/` otomatis membaca `versionName` dari `build.gradle.kts`, membangun kedua APK (`UraiNada-Lite-vX.Y.Z.apk` & `UraiNada-Pro-vX.Y.Z.apk`) via GitHub Actions (`.github/workflows/build-apk.yml`), dan menerbitkan kartu rilis versi baru (`vX.Y.Z`, bertanda `Latest`) sekaligus menyinkronkan alias `android-latest`.
