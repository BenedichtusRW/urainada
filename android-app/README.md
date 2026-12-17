# UraiNada Android (`Lite` & `Pro`)

Aplikasi Android Native Kotlin (minSdk 28 / Android 9+, targetSdk 35 / Android 15) dengan animasi splash screen kinetik native (`U -> n`), navigasi hybrid adaptif (Bottom Bar di Portrait & Left Rail di Landscape), kontrol efek audio sistem, pemutaran latar belakang YouTube/YT Music, Anti-Blokir bawaan, dan pengunduh Audio/Video adaptif lokal (`Rp 0` server).

## Dua Edisi (Gradle Product Flavors)

1. **`UraiNada Lite`** (`id.web.bened.urainada.lite`, ~1 MB)
   - **Navigasi Hybrid Adaptif**: Bottom Bar 1-jempol di Portrait & Navigation Rail ramping di sisi kiri saat Landscape; seluruh konfigurasi terpusat di sheet **Setelan**.
   - **Animasi Splash Screen Kinetik Native (`60-120fps`)**: transisi gelap mulus tanpa kedipan ikon ganda di Android 12–15, sinkron dengan intro logo `U -> n` pada web UraiNada.
   - **Kontrol Efek Real-Time**: 6 Preset FX (`Normal`, `Slowed Reverb`, `Nightcore`, `Bass Boost`, `Lo-Fi`, `Konser`), 5 Preset EQ (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`), EQ 3-Band + Kurva Live, Virtualizer 3D / Reverb, Limiter, Volume (dengan fallback EQ hardware otomatis di semua ROM Android).
   - **Panel Mengambang (`SYSTEM_ALERT_WINDOW`)** dengan ikon mark `U-n` bersih di atas Spotify, YouTube, YT Music, TikTok, adaptif Portrait & Landscape.
   - **Browser Musik Bawaan**: Background Play layar mati, Mode Desktop lintas-situs (`1180px`), Kunci Landscape Native, tombol `Tempel` 1-klik, dukungan Android Share (`ACTION_SEND`), serta **Saklar `Anti-Blokir` (`DoH 1.1.1.1` + `TLS SNI Split` lokal) & `Proxy Kustom` (`HTTP/SOCKS5`)**.

2. **`UraiNada Pro`** (`id.web.bened.urainada.pro`, `arm64-v8a`)
   - Seluruh fitur **UraiNada Lite** (dengan `Anti-Blokir` / `Proxy Kustom` otomatis tersambung ke Browser & mesin unduh `yt-dlp`).
   - **Tombol Unduh Mengambang (FAB)** di sudut kanan bawah Browser (tetap tersedia di mode Fullscreen) + tab **Unduhan** khusus riwayat file tersimpan.
   - Unduh **Audio** (`MP3 48k/128k/192k/256k/320k`, `M4A`, `OGG`, `WAV`, `FLAC`) & **Video** (`MP4`, `MOV`, `MKV`, `WEBM` `144p`–`1080p HD`) dengan perkiraan MB + mode **`Original (Asli)`** atau **`Pakai Efek UraiNada`** (tab Video otomatis sembunyi pada situs audio-only seperti SoundCloud).
   - **Detektor Stream HTML5 Web Umum** (`<video>` / `<audio>` / `.m3u8` / `.mp4` / `.mp3`) untuk situs yang tidak didukung `yt-dlp`.
   - File tersimpan otomatis ke `Download/UraiNada` + pembaruan mesin **`yt-dlp`** (`Stable` & `Nightly`) langsung dari menu **Setelan**.

## Cloud Build (0 MB SDK Lokal)

Setiap push ke `main` pada folder `android-app/` otomatis membaca `versionName` dari `build.gradle.kts`, membangun kedua APK (`UraiNada-Lite-vX.Y.Z.apk` & `UraiNada-Pro-vX.Y.Z.apk`) via GitHub Actions (`.github/workflows/build-apk.yml`), dan menerbitkan kartu rilis versi baru (`vX.Y.Z`, bertanda `Latest`) sekaligus menyinkronkan alias `android-latest`.
