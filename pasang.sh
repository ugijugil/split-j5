#!/bin/bash
# Memasang atau memperbarui Split J5 di head unit.   ./pasang.sh IP_J5:5555
# Launcher J5 menghapus ikon aplikasi yang diperbarui dengan "install -r" dan hanya menambah ikon untuk
# aplikasi baru. Jadi aplikasi lama dicopot dulu; kunci izin HP dan setelannya disimpan lalu dikembalikan.
set -euo pipefail
cd "$(dirname "$0")"
[ $# = 1 ] || { echo "Pakai: ./pasang.sh IP_J5:5555"; exit 1; }
ADB="$(command -v adb || echo "${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb")"
j5() { "$ADB" -s "$1" "${@:2}"; }
PKG=id.petaj5 DIR=/data/data/id.petaj5 KEEP=/data/local/tmp/split-simpan.tar
APK=split-j5.apk
[ -f "$APK" ] || APK=$(ls split-j5-*.apk 2>/dev/null | head -1 || true)
[ -n "$APK" ] && [ -f "$APK" ] && [ -f ke-android-auto.apk ] || { echo "APK split-j5.apk dan ke-android-auto.apk tidak ada. Jalankan ./build.sh atau unduh dari halaman Rilis."; exit 1; }
read -r -p "Mobil parkir, posisi P, rem parkir aktif? (y/t) " ok
[ "$ok" = y ] || exit 1

saved=0
if j5 "$1" shell pm list packages "$PKG" | tr -d '\r' | grep -qx "package:$PKG"; then
    if j5 "$1" shell "[ -f $DIR/files/adb.key ]"; then
        j5 "$1" shell "am force-stop $PKG; umask 077; cd $DIR && tar cf $KEEP files/adb.key files/adb.pub \$([ -d shared_prefs ] && echo shared_prefs)"
        [ "$(j5 "$1" shell "tar tf $KEEP | grep -c adb.key" | tr -d '\r')" = 1 ] || { echo "Kunci gagal disimpan; dibatalkan"; exit 1; }
        saved=1
    fi
    j5 "$1" uninstall "$PKG"
fi
j5 "$1" install "$APK"
if [ "$saved" = 1 ]; then
    j5 "$1" shell "U=\$(stat -c %u $DIR); cd $DIR && tar xf $KEEP && chown -R \$U:\$U files && { [ ! -d shared_prefs ] || chown -R \$U:\$U shared_prefs; } && restorecon -R $DIR 2>/dev/null; rm -f $KEEP"
fi
# Supaya bisa kembali ke depan setelah tertutup Android Auto
j5 "$1" shell "appops set $PKG SYSTEM_ALERT_WINDOW allow; appops set $PKG GET_USAGE_STATS allow"
# Hanya bila belum ada, supaya ikonnya tidak dihapus launcher
j5 "$1" shell pm list packages "$PKG.auto" | tr -d '\r' | grep -qx "package:$PKG.auto" || j5 "$1" install ke-android-auto.apk
echo "Selesai. Ikon Split J5 dan Ke Android Auto ada di layar utama."
