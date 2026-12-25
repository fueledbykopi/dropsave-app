# DropSave

Aplikasi Android ringan bergaya **iOS Liquid Glass** untuk mengunduh video & audio langsung dari tautan media sosial populer — tanpa server tambahan, tanpa iklan, dan langsung tersimpan ke Galeri.

## Platform Didukung
- **TikTok** (tanpa watermark)
- **Instagram** (Reels & Post publik)
- **X / Twitter**
- **YouTube** (Video & Shorts)
- **Facebook** (Reels & Video)
- **Threads**, **Reddit**, **Pinterest**, **Twitch**, dan ratusan situs lainnya (berbasis `yt-dlp`).

## Fitur Utama
- **UI ala iOS terbaru (Liquid Glass)**: Kartu kaca transparan, Light & Dark Mode otomatis, segmented control kualitas, dan floating capsule tab bar.
- **Ringan & Cepat**: ABI split (`arm64-v8a` & `armeabi-v7a`) agar ukuran APK tetap ramping, inisialisasi engine di background.
- **1-Tap Share**: Cukup tekan *Bagikan (Share)* dari TikTok/IG/X/YouTube lalu pilih **DropSave**.
- **Pilihan Kualitas**: Terbaik (MP4), 1080p, 720p, atau ekstrak Audio MP3.
- **Simpan Langsung ke Galeri**: Otomatis masuk ke `Movies/DropSave` dan `Music/DropSave` via `MediaStore`.
- **Update Engine 1-Klik**: Bisa perbarui `yt-dlp` langsung dari menu Pengaturan di dalam aplikasi.

## Build Otomatis via GitHub Actions
Push repo ini ke GitHub (`main` / `master`) atau jalankan workflow secara manual di tab **Actions** → **Build and Release DropSave APK**.
APK yang sudah ditandatangani (`arm64-v8a` untuk HP modern, `armeabi-v7a` untuk HP lama) akan otomatis tersedia di **Artifacts** dan **GitHub Releases**.
