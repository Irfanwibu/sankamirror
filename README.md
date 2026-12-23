# SankaMirror

Mirror layar Android ke browser di jaringan lokal, pengganti scrcpy yang error.
Video H.264 + audio internal AAC, delay rendah, kualitas 480p/720p/1080p dan 30/60 fps
bisa diganti dari aplikasi atau dari halaman web tanpa restart.

## Download

APK: https://github.com/Irfanwibu/sankamirror/raw/main/SankaMirror.apk

## Install

1. Download `SankaMirror.apk` di HP, buka file-nya, izinkan install dari sumber ini kalau diminta.
2. Buka SankaMirror, izinkan mikrofon (buat audio internal) dan notifikasi.

## Cara pakai

1. Nyalakan hotspot HP, sambungkan Mac ke hotspot itu.
2. Di aplikasi pilih kualitas (720p 30fps paling aman buat hotspot), tekan **MULAI MIRROR**.
3. Izinkan perekaman layar — Android mewajibkan izin ini setiap kali mulai, tidak bisa dihilangkan.
4. Aplikasi menampilkan alamat seperti `http://192.168.43.1:8080`. Buka alamat itu di **Chrome** Mac.
5. Di halaman web tekan **Aktifkan Suara** (browser mewajibkan klik sebelum audio jalan).
6. Buat TikTok LIVE Studio: tambah sumber Window Capture, pilih jendela Chrome SankaMirror.
   Suara masuk lewat audio desktop Chrome, aktifkan di mixer LIVE Studio.
7. Stop dari aplikasi atau tombol STOP di notifikasi.

## Catatan jujur

- **Hanya jaringan lokal.** Siapa pun di hotspot/WiFi yang sama bisa membuka alamat mirror.
  Jangan pakai di WiFi publik. Tidak ada server luar, tidak ada akun, tidak ada analitik.
- **Audio internal bisa diblokir aplikasi sumber.** Android memberi hak ke tiap aplikasi
  untuk menolak direkam audionya (AudioPlaybackCapture opt-out). Kalau TikTok/YouTube
  suaranya tidak masuk tapi aplikasi lain masuk, itu aturan aplikasinya.
- **Layar hitam** di sebagian aplikasi (Netflix, perbankan, DRM) juga aturan Android.
- 1080p 60fps butuh bandwidth hotspot besar; kalau patah-patah turun ke 720p 30fps.
- Selama mirror jalan, Android menahan notifikasi melayang (heads-up) demi
  privasi screen-sharing — notifikasi lain tetap masuk ke panel, dan kembali
  normal setelah mirror berhenti. Aplikasi ini tidak menyentuh DND.
- Viewer butuh Chrome (WebCodecs). Safari belum mendukung decode H.264 WebCodecs
  sebaik Chrome; halaman akan menampilkan pesan kalau tidak didukung.

## Teknis

- Android native (Java), MediaProjection + MediaCodec H.264 hardware encode,
  AudioPlaybackCapture + AAC 128 kbps.
- Server HTTP/WebSocket tertanam di aplikasi (port 8080), viewer WebCodecs
  `optimizeForLatency`, frame dibuang kalau decoder antre supaya delay tidak numpuk.
- Min Android 10 (API 29), tanpa root.
- Build: `./build.sh` (javac + d8 + aapt2, tanpa Gradle), APK ditandatangani debug key.

Versi 1.0.1 — perbaikan bug WebSocket (header panjang frame >64KB rusak,
viewer putus-menyambung ulang terus), notifikasi mirror dibuat terlihat,
status viewer/encoder di aplikasi, detail error di halaman web. 2026-12-23.
Versi 1.0.0 — dibuat buat Iky, 2026-12-23.
