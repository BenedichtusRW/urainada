# UraiNada Android (`Lite` & `Pro`)

Aplikasi Android Native Kotlin (minSdk 28 / Android 9+, targetSdk 35 / Android 15) untuk kontrol efek audio sistem, pemutaran latar belakang YouTube/YT Music, dan pengunduh media lokal (`Rp 0` server).

## Dua Edisi (Gradle Product Flavors)

1. **`UraiNada Lite`** (`id.web.bened.urainada.lite`, ~1 MB)
   - Kontrol Efek Real-Time: 6 Preset FX (`Normal`, `Slowed Reverb`, `Nightcore`, `Bass Boost`, `Lo-Fi`, `Konser`), 5 Preset EQ (`Netral`, `Bass Kuat`, `Vokal Jernih`, `Hangat`, `Radio`), EQ 3-Band + Kurva Live, Reverb, Limiter, Volume.
   - Panel Mengambang (`SYSTEM_ALERT_WINDOW`) di atas Spotify, YouTube, YT Music, TikTok, adaptif Portrait (1 kolom) & Landscape (2 kolom).
   - Browser Musik bawaan dengan Background Play layar mati, Mode Desktop, Kunci Landscape Native, tombol `Tempel` 1-klik, dan dukungan Android Share (`ACTION_SEND`) dari browser/aplikasi lain.

2. **`UraiNada Pro`** (`id.web.bened.urainada.pro`, `arm64-v8a`)
   - Seluruh fitur **UraiNada Lite**, ditambah mesin unduh 100% lokal di perangkat (`yt-dlp` + `FFmpeg` via `youtubedl-android 0.18.1`).
   - Unduh **Audio** (`MP3 48k/128k/192k/256k/320k`, `M4A`, `OGG`, `WAV`, `FLAC`) dan **Video** (`MP4`, `MOV`, `MKV`, `WEBM` `144p`–`1080p HD`) dengan perkiraan ukuran MB.
   - Mode **`Original (Asli)`** atau **`Pakai Efek UraiNada`** (render langsung Slowed + Reverb, Nightcore, Bass Boost, EQ, Pitch ke file hasil unduhan via FFmpeg).
   - File tersimpan otomatis ke `Download/UraiNada` + tab **Unduhan** (antrean progres, riwayat permanen, Putar, Bagikan, Hapus).
   - **Auto-Update Mesin `yt-dlp`** (Stable & Nightly) langsung di dalam aplikasi tanpa perlu install ulang APK jika YouTube mengubah cipher.

## Cloud Build (0 MB SDK Lokal)

Setiap push ke `main` pada folder `android-app/` otomatis membangun kedua APK (`UraiNada-Lite-v1.1.0.apk` & `UraiNada-Pro-v1.1.0.apk`) via GitHub Actions (`.github/workflows/build-apk.yml`) dan mempublikasikannya ke GitHub Release `android-latest`.
