# UraiNada Android (`Lite` & `Pro`)

Aplikasi Android Native Kotlin (minSdk 28 / Android 9+, targetSdk 35 / Android 15) untuk kontrol efek audio sistem, pemutaran latar belakang YouTube/YT Music, Anti-Blokir bawaan, dan pengunduh media adaptif lokal (`Rp 0` server).

## Dua Edisi (Gradle Product Flavors)

1. **`UraiNada Lite`** (`id.web.bened.urainada.lite`, ~1 MB)
   - Kontrol Efek Real-Time: 6 Preset FX (`Normal`, `Slowed Reverb`, `Nightcore`, `Bass Boost`, `Lo-Fi`, `Konser`), 5 Preset EQ (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`), EQ 3-Band + Kurva Live, Reverb, Limiter, Volume.
   - Panel Mengambang (`SYSTEM_ALERT_WINDOW`) di atas Spotify, YouTube, YT Music, TikTok, adaptif Portrait (1 kolom) & Landscape (2 kolom).
   - Browser Musik bawaan dengan Background Play layar mati, Mode Desktop, Kunci Landscape Native, tombol `Tempel` 1-klik, dukungan Android Share (`ACTION_SEND`), serta **Saklar `Anti-Blokir` (`DoH 1.1.1.1` + `TLS SNI Split` lokal) & `Proxy Kustom` (`HTTP/SOCKS5`)**.

2. **`UraiNada Pro`** (`id.web.bened.urainada.pro`, `arm64-v8a`)
   - Seluruh fitur **UraiNada Lite** (dengan `Anti-Blokir` / `Proxy Kustom` otomatis tersambung ke Browser, `yt-dlp`, dan Unduh Foto).
   - Unduh **Audio** (`MP3 48k/128k/192k/256k/320k`, `M4A`, `OGG`, `WAV`, `FLAC`) & **Video** (`MP4`, `MOV`, `MKV`, `WEBM` `144p`–`1080p HD`) dengan perkiraan MB + mode **`Original (Asli)`** atau **`Pakai Efek UraiNada`**.
   - **Unduh Foto Asli Adaptif**: tekan lama 1 foto di Browser atau buka Popup Galeri Foto halaman (default `0` tercentang, unduh 1-per-1 atau pilih beberapa + estimasi `KB/MB` via `HTTP HEAD` + verifikasi *Magic Bytes* `PNG`/`JPG`/`WEBP`/`GIF` tanpa konversi ulang).
   - **Detektor Stream HTML5 Web Umum** (`<video>` / `<audio>` / `.m3u8` / `.mp4` / `.mp3`) untuk situs yang tidak didukung `yt-dlp`.
   - File tersimpan otomatis ke `Download/UraiNada` + tab **Unduhan** & tombol **Update Mesin `yt-dlp`** (`Stable` & `Nightly`).

## Cloud Build (0 MB SDK Lokal)

Setiap push ke `main` pada folder `android-app/` otomatis membangun kedua APK (`UraiNada-Lite-v1.2.0.apk` & `UraiNada-Pro-v1.2.0.apk`) via GitHub Actions (`.github/workflows/build-apk.yml`) dan mempublikasikannya ke GitHub Release `android-latest`.
