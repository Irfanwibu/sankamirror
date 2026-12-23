#!/bin/bash
# SankaMirror lewat kabel USB (ADB port forwarding)
# Klik dua kali file ini. Internet Mac tetap dari WiFi/hotspot,
# kabel cuma membawa jalur mirror-nya saja.

PORT=8080
TOOLS_DIR="$HOME/SankaMirror-tools"

echo "==============================================="
echo "  SankaMirror - Mirror lewat Kabel USB"
echo "==============================================="
echo

# ---------- Cari adb ----------
ADB=""
for cand in \
  "$HOME/Library/Android/sdk/platform-tools/adb" \
  "/opt/homebrew/bin/adb" \
  "/usr/local/bin/adb" \
  "$TOOLS_DIR/platform-tools/adb"; do
  if [ -x "$cand" ]; then ADB="$cand"; break; fi
done
if [ -z "$ADB" ] && command -v adb >/dev/null 2>&1; then
  ADB="$(command -v adb)"
fi

# ---------- Download adb resmi Google kalau belum ada ----------
if [ -z "$ADB" ]; then
  echo "adb belum ada di Mac ini. Download platform-tools resmi Google dulu..."
  mkdir -p "$TOOLS_DIR"
  ZIP="$TOOLS_DIR/platform-tools.zip"
  URL="https://dl.google.com/android/repository/platform-tools-latest-darwin.zip"
  if curl -fL --progress-bar "$URL" -o "$ZIP"; then
    (cd "$TOOLS_DIR" && unzip -oq platform-tools.zip)
    rm -f "$ZIP"
    ADB="$TOOLS_DIR/platform-tools/adb"
    chmod +x "$ADB" 2>/dev/null
    # Hilangkan karantina Gatekeeper untuk binary hasil download
    xattr -dr com.apple.quarantine "$TOOLS_DIR/platform-tools" 2>/dev/null
    echo "adb siap: $ADB"
  else
    echo
    echo "GAGAL download adb. Cek koneksi internet Mac, lalu klik dua kali lagi."
    echo "Tekan Enter untuk menutup."
    read -r _
    exit 1
  fi
fi
echo "Pakai adb: $ADB"
echo

# ---------- Tunggu HP tersambung ----------
echo "Menunggu HP... pastikan:"
echo "  1. Kabel USB data tersambung (bukan kabel cas saja)"
echo "  2. Debugging USB menyala di HP"
echo "  3. SankaMirror di HP sudah MULAI MIRROR"
echo

STATE=""
for i in $(seq 1 60); do
  STATE="$("$ADB" get-state 2>/dev/null)"
  if [ "$STATE" = "device" ]; then break; fi
  # Cek unauthorized
  if "$ADB" devices 2>/dev/null | grep -q "unauthorized"; then
    echo "HP minta izin. Di layar HP, ketuk IZINKAN / ALLOW"
    echo "pada popup 'Izinkan debugging USB?', centang"
    echo "'Selalu izinkan dari komputer ini', lalu tunggu..."
    echo
  fi
  sleep 2
done

if [ "$STATE" != "device" ]; then
  echo "HP tidak terdeteksi. Cek lagi:"
  echo "  - Kabelnya kabel data? Kabel cas saja tidak bisa."
  echo "  - Coba port USB lain / lepas-pasang kabelnya."
  echo "  - Di HP: Pengaturan > Opsi pengembang > Debugging USB harus NYALA."
  echo "  - Kalau muncul popup izin di HP, ketuk IZINKAN."
  echo
  echo "Tekan Enter untuk menutup."
  read -r _
  exit 1
fi

MODEL="$("$ADB" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
echo "HP terdeteksi: ${MODEL:-Android}"
echo

# ---------- Port forwarding ----------
# Bersihkan forward lama yang mungkin nyangkut, lalu pasang baru.
"$ADB" forward --remove "tcp:$PORT" >/dev/null 2>&1
if ! "$ADB" forward "tcp:$PORT" "tcp:$PORT" >/dev/null 2>&1; then
  echo "Gagal memasang jalur kabel (port $PORT mungkin dipakai aplikasi lain)."
  echo "Tutup aplikasi yang memakai port $PORT, lalu klik dua kali lagi."
  echo "Tekan Enter untuk menutup."
  read -r _
  exit 1
fi

# Verifikasi forward terdaftar
if "$ADB" forward --list 2>/dev/null | grep -q "tcp:$PORT"; then
  echo "Jalur kabel aktif: localhost:$PORT -> HP:$PORT"
else
  echo "Jalur kabel sepertinya belum aktif. Coba lepas-pasang kabel, lalu ulangi."
fi
echo

# ---------- Buka viewer ----------
URL_VIEW="http://localhost:$PORT"
echo "Membuka $URL_VIEW ..."
if [ -d "/Applications/Google Chrome.app" ]; then
  open -a "Google Chrome" "$URL_VIEW"
else
  open "$URL_VIEW"
fi

echo
echo "==============================================="
echo "  Mirror lewat kabel jalan."
echo "  Kalau gambar belum muncul: pastikan SankaMirror"
echo "  di HP sudah MULAI MIRROR, lalu refresh halaman."
echo
echo "  Jendela ini JANGAN ditutup selama mirror."
echo "  Selesai? Tekan Ctrl+C untuk memutus jalur kabel."
echo "==============================================="

cleanup() {
  echo
  echo "Memutus jalur kabel..."
  "$ADB" forward --remove "tcp:$PORT" >/dev/null 2>&1
  echo "Beres. Jendela boleh ditutup."
  exit 0
}
trap cleanup INT TERM

# Tetap jalan sampai Ctrl+C
while true; do sleep 3600; done
