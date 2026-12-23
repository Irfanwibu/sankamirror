# SankaMirror lewat Kabel USB

Mirror layar HP ke Mac lewat kabel: lebih stabil dan delay lebih kecil
daripada hotspot. **Internet Mac tetap dari WiFi/hotspot** — kabel cuma
membawa jalur mirror-nya saja, tidak mengganggu koneksi internet.

## Persiapan sekali saja di HP

1. Buka **Pengaturan > Tentang ponsel**, ketuk **Versi MIUI/HyperOS**
   (atau Nomor bentukan) 7 kali sampai muncul "Anda sekarang pengembang".
2. Buka **Pengaturan > Pengaturan tambahan > Opsi pengembang**,
   nyalakan **Debugging USB**.
3. Siapkan **kabel USB data** (kabel cas saja tidak bisa dipakai).

## Cara pakai tiap kali mirror

1. Di HP: buka **SankaMirror**, tekan **MULAI MIRROR**, izinkan perekaman layar.
2. Colok kabel USB dari HP ke Mac.
3. Di Mac: klik dua kali **MirrorKabel.command**.
   - Pertama kali, script download adb resmi Google otomatis
     (masuk folder `~/SankaMirror-tools`), berikutnya langsung jalan.
   - Kalau di HP muncul popup "Izinkan debugging USB?", ketuk
     **IZINKAN**, centang **Selalu izinkan dari komputer ini**.
4. Chrome terbuka sendiri ke `http://localhost:8080` — gambar mirror muncul.
5. Selesai mirror: tekan **Ctrl+C** di jendela script untuk memutus jalur kabel.

Catatan: jendela script jangan ditutup selama mirror jalan.

## Kalau macOS menolak membuka script

Klik kanan **MirrorKabel.command > Buka > Buka**. Sekali saja,
berikutnya klik dua kali biasa.

## Troubleshooting

- **HP tidak terdeteksi** — kabelnya mungkin kabel cas saja; ganti kabel
  data. Coba port USB lain. Pastikan Debugging USB menyala.
- **"unauthorized" / HP minta izin terus** — lihat layar HP, ketuk
  IZINKAN pada popup debugging USB. Kalau popup tidak muncul, lepas
  kabel, di Opsi pengembang ketuk "Cabut otorisasi debugging USB",
  lalu colok lagi.
- **Port 8080 dipakai aplikasi lain** — tutup aplikasi itu, atau
  restart Mac, lalu klik dua kali lagi.
- **Halaman terbuka tapi gambar hitam** — SankaMirror di HP belum
  MULAI MIRROR, atau tab viewer lama masih terbuka. Tutup tab lama,
  refresh halaman.
- **Download adb gagal** — cek internet Mac (hotspot menyala), lalu
  klik dua kali lagi.
