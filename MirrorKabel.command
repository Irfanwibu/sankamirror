#!/bin/bash
# SankaMirror lewat kabel USB (ADB port forwarding)
# Klik dua kali file ini SEKALI, biarkan jendelanya terbuka.
# Kabel dicabut lalu dicolok lagi? Jalur mirror pulih sendiri,
# tidak perlu menjalankan ulang. Ctrl+C untuk berhenti.
# Internet Mac tetap dari WiFi/hotspot, kabel cuma jalur mirror.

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

# ---------- Watchdog kabel: pulih sendiri saat cabut-colok ----------
echo "Menunggu HP... pastikan:"
echo "  1. Kabel USB data tersambung (bukan kabel cas saja)"
echo "  2. Debugging USB menyala di HP"
echo "  3. SankaMirror di HP sudah MULAI MIRROR"
echo
echo "Script ini jalan terus sebagai penjaga jalur kabel."
echo "Kabel dicabut/dicolok lagi kapan pun, mirror pulih sendiri."
echo "JANGAN tutup jendela ini selama mirror. Ctrl+C = berhenti."
echo

cleanup() {
  echo
  echo "Memutus jalur kabel..."
  "$ADB" forward --remove "tcp:$PORT" >/dev/null 2>&1
  echo "Beres. Jendela boleh ditutup."
  exit 0
}
trap cleanup INT TERM

# Ambil serial + state device pertama dari `adb devices`.
# Output: "<serial> <state>" atau kosong kalau tidak ada HP.
device_info() {
  "$ADB" devices 2>/dev/null | awk 'NR>1 && NF>=2 {print $1, $2; exit}'
}

FORWARDED_SERIAL=""
BROWSER_OPENED=0
LAST_STATE=""

while true; do
  INFO="$(device_info)"
  SERIAL="$(echo "$INFO" | awk '{print $1}')"
  STATE="$(echo "$INFO" | awk '{print $2}')"

  if [ "$STATE" = "device" ] && [ -n "$SERIAL" ]; then
    if [ "$FORWARDED_SERIAL" != "$SERIAL" ]; then
      # HP (baru) terdeteksi / kabel baru dicolok: pasang ulang forward.
      MODEL="$("$ADB" -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
      echo "HP terdeteksi: ${MODEL:-Android} ($SERIAL)"
      "$ADB" -s "$SERIAL" forward --remove "tcp:$PORT" >/dev/null 2>&1
      if "$ADB" -s "$SERIAL" forward "tcp:$PORT" "tcp:$PORT" >/dev/null 2>&1 \
         && "$ADB" -s "$SERIAL" forward --list 2>/dev/null | grep -q "tcp:$PORT"; then
        FORWARDED_SERIAL="$SERIAL"
        echo "Jalur kabel aktif: localhost:$PORT -> HP:$PORT"
        if [ "$BROWSER_OPENED" = "0" ]; then
          BROWSER_OPENED=1
          echo "Membuka http://localhost:$PORT ..."
          if [ -d "/Applications/Google Chrome.app" ]; then
            open -a "Google Chrome" "http://localhost:$PORT"
          else
            open "http://localhost:$PORT"
          fi
          echo "Kalau gambar belum muncul: pastikan SankaMirror di HP"
          echo "sudah MULAI MIRROR, lalu refresh halaman."
        else
          echo "Mirror harusnya pulih sendiri di tab yang sudah terbuka."
        fi
      else
        echo "Gagal memasang jalur kabel (port $PORT dipakai aplikasi lain?)."
        echo "Mencoba lagi..."
        FORWARDED_SERIAL=""
        sleep 3
      fi
    fi
    LAST_STATE="device"
  elif [ "$STATE" = "unauthorized" ]; then
    if [ "$LAST_STATE" != "unauthorized" ]; then
      echo "HP minta izin. Di layar HP, ketuk IZINKAN / ALLOW pada popup"
      echo "'Izinkan debugging USB?', centang 'Selalu izinkan dari"
      echo "komputer ini'. Script ini menunggu, tidak perlu diulang."
    fi
    FORWARDED_SERIAL=""
    LAST_STATE="unauthorized"
  else
    if [ "$LAST_STATE" = "device" ]; then
      echo "Kabel tercabut / HP hilang. Menunggu dicolok lagi..."
      echo "(tab mirror di browser jangan ditutup, nanti pulih sendiri)"
    elif [ "$LAST_STATE" != "waiting" ]; then
      echo "HP belum terdeteksi. Colok kabel data + nyalakan Debugging USB."
    fi
    FORWARDED_SERIAL=""
    LAST_STATE="waiting"
  fi

  sleep 2
done
