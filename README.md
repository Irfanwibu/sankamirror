# SankaMirror

Mirror layar Android ke browser di jaringan lokal, pengganti scrcpy yang error.
Video H.264 + audio internal PCM, delay rendah, kualitas 480p/720p/1080p dan 30/60 fps
bisa diganti dari aplikasi atau dari halaman web tanpa restart. Rotasi otomatis:
main game landscape (mis. Mobile Legends) mirror ikut landscape, balik portrait
juga otomatis, tanpa reconnect.

## Download

APK: https://github.com/Irfanwibu/sankamirror/raw/main/SankaMirror.apk

## Install

1. Download `SankaMirror.apk` di HP, buka file-nya, izinkan install dari sumber ini kalau diminta.
2. Buka SankaMirror, izinkan mikrofon (buat audio internal) dan notifikasi.
3. Kalau muncul tombol **"Izinkan jalan di latar belakang (anti putus)"**, tekan dan
   izinkan — HyperOS suka membunuh aplikasi latar belakang, ini mencegah mirror
   putus sendiri di tengah jalan.

## Cara pakai

1. Nyalakan hotspot HP, sambungkan Mac ke hotspot itu.
2. Di aplikasi pilih kualitas (720p 30fps paling aman buat hotspot), tekan **MULAI MIRROR**.
3. Izinkan perekaman layar — Android mewajibkan izin ini setiap kali mulai, tidak bisa dihilangkan.
4. Aplikasi menampilkan alamat seperti `http://192.168.43.1:8080`. Buka alamat itu di **Chrome atau Safari** Mac.
5. Di halaman web tekan **Aktifkan Suara** (browser mewajibkan klik sebelum audio jalan).
6. Buat TikTok LIVE Studio: tambah sumber Window Capture, pilih jendela browser SankaMirror.
   Suara masuk lewat audio desktop browser, aktifkan di mixer LIVE Studio.
7. Stop dari aplikasi atau tombol STOP di notifikasi.

## Catatan jujur

- **Hanya jaringan lokal.** Siapa pun di hotspot/WiFi yang sama bisa membuka alamat mirror.
  Jangan pakai di WiFi publik. Tidak ada server luar, tidak ada akun, tidak ada analitik.
- **Audio internal bisa diblokir aplikasi sumber.** Android memberi hak ke tiap aplikasi
  untuk menolak direkam audionya (AudioPlaybackCapture opt-out). Kalau suara game/aplikasi
  tertentu tidak masuk tapi aplikasi lain masuk, itu aturan aplikasinya. scrcpy bisa
  menangkapnya karena server scrcpy berjalan sebagai shell (uid 2000) dengan hak capture
  output mix istimewa — aplikasi biasa seperti SankaMirror tidak punya hak itu dan tidak
  bisa mendapatkannya tanpa root/ADB. Diagnostik di halaman web membedakan "audio senyap
  dari HP" (stream jalan tapi isinya bisu = opt-out) vs tidak ada frame audio sama sekali.
- **Layar hitam** di sebagian aplikasi (Netflix, perbankan, DRM) juga aturan Android.
- 1080p 60fps butuh bandwidth hotspot besar; kalau patah-patah turun ke 720p 30fps.
- Selama mirror jalan, Android menahan notifikasi melayang (heads-up) demi
  privasi screen-sharing — notifikasi lain tetap masuk ke panel, dan kembali
  normal setelah mirror berhenti. Aplikasi ini tidak menyentuh DND.
- Viewer memakai decoder H.264 software Broadway.js (WebAssembly), cara yang
  sama dengan ws-scrcpy. Jalan di alamat HTTP lokal biasa di Chrome maupun
  Safari — tidak butuh HTTPS/secure context dan tidak butuh MSE. Konsekuensinya
  decode memakai CPU Mac: 720p30 aman, 1080p60 bisa berat di Mac Intel lama.
- Kalau habis update aplikasi tampilannya masih versi lama, tutup tab viewer
  lalu buka lagi alamatnya (halaman disajikan no-store, tapi tab lama yang
  masih terbuka tetap menjalankan kode lama).

## Teknis

- Android native (Java), MediaProjection + MediaCodec H.264 hardware encode,
  AudioPlaybackCapture (usage MEDIA/GAME/UNKNOWN saja, yang resmi diizinkan),
  PCM 16-bit dengan tangga fallback format 48kHz stereo → 44,1kHz stereo →
  48kHz mono → 44,1kHz mono. Status audio (tahap init, format terpilih, error
  persis, jumlah restart, chunk, level dB) tampil di aplikasi.
- Anti putus: foreground service + partial wake lock + WiFi lock low-latency,
  keepalive WebSocket dua arah, antrean kirim terbatas (viewer lambat =
  frame dibuang, koneksi tidak diputus), satu viewer (tab baru menggantikan
  tab lama), reconnect viewer dengan backoff + minta keyframe + config
  video/audio dikirim ulang, jadi gambar+suara pulih tanpa restart aplikasi.
- Server HTTP/WebSocket tertanam di aplikasi (port 8080), menyajikan viewer +
  decoder Broadway.js dari assets (tanpa CDN, jalan offline di jaringan lokal).
  Encoder dipaksa profil H.264 Baseline supaya decoder software sanggup.
  Broadway.js: BSD-3-Clause + Apache-2.0 (assets/LICENSE-broadway.txt),
  YUVCanvas: MIT (header di file). Audio PCM dijadwalkan sebagai AudioBuffer
  WebAudio dengan jitter buffer 280ms di halaman.
- Min Android 10 (API 29), tanpa root.
- Build: `./build.sh` (javac + d8 + aapt2, tanpa Gradle), APK ditandatangani debug key.

Versi 1.0.4 — perbaikan audio: PCM mentah + jitter buffer (suara patah-patah
hilang), thread audio dipisah dari flag video (dulu mati permanen saat rotasi
landscape/ganti kualitas sehingga suara game hilang), capture semua usage yang
bisa, restart otomatis saat AudioRecord error, diagnostik level audio (dB) di
aplikasi dan web. Stabilitas koneksi: keepalive ping/pong dua arah, antrean
kirim terbatas (viewer lambat: frame dibuang, bukan diputus), satu viewer
(tab baru menggantikan tab lama), reconnect backoff + minta keyframe,
diagnostik alasan/jumlah putus di aplikasi. 2026-12-23.
Versi 1.0.3 — viewer ganti decoder software Broadway.js (WASM, jalur ws-scrcpy)
supaya gambar tampil di HTTP lokal di Chrome maupun Safari; MSE/WebCodecs
dihapus. Encoder Baseline, halaman no-store + versi tampil di diagnostik,
audio ADTS+WebAudio. 2026-12-23.
Versi 1.0.2 — auto-rotate portrait/landscape; perbaikan layar hitam: WebCodecs tidak tersedia di HTTP lokal
(bukan secure context) sehingga viewer sekarang memakai MSE; diagnostik
terima/tampil selalu tampil di halaman web. 2026-12-23.
Versi 1.0.1 — perbaikan bug WebSocket (header panjang frame >64KB rusak,
viewer putus-menyambung ulang terus), notifikasi mirror dibuat terlihat,
status viewer/encoder di aplikasi, detail error di halaman web. 2026-12-23.
Versi 1.0.0 — dibuat buat Iky, 2026-12-23.
