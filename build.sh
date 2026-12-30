#!/bin/bash
# Membuat split-j5.apk langsung dengan alat Android SDK (tanpa Gradle).
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/36.0.0"
JAR="$SDK/platforms/android-34/android.jar"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
KEY=debug.keystore

rm -rf build && mkdir -p build/classes
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o build/base.apk build/res.zip --java build/gen
# Bentuk API internal, hanya untuk kompilasi
javac -Xlint:-options --release 11 -cp "$JAR" -d build/stub stub/android/app/*.java
javac -Xlint:-options --release 11 -cp "$JAR":build/stub -d build/classes src/id/petaj5/*.java build/gen/id/petaj5/R.java
# Uji logika sebelum APK dibuat
javac -d build/test -cp build/classes:"$JAR" test/id/petaj5/WireTest.java
java -cp build/classes:build/test id.petaj5.WireTest
(cd build && jar cf classes.jar -C classes .)
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 31 --lib "$JAR" --classpath build/stub --output build build/classes.jar
(cd build && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android \
  -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=J5 Debug" 2>/dev/null
"$BT/apksigner" sign --ks "$KEY" --ks-pass pass:android --out split-j5.apk build/aligned.apk
rm -f split-j5.apk.idsig
"$BT/apksigner" verify split-j5.apk

# Aplikasi kecil berisi ikon "Ke Android Auto"
mkdir -p build/auto/classes
"$BT/aapt2" compile --dir auto/res -o build/auto/res.zip
"$BT/aapt2" link -I "$JAR" --manifest auto/AndroidManifest.xml -o build/auto/base.apk build/auto/res.zip
javac -Xlint:-options --release 11 -cp "$JAR" -d build/auto/classes auto/src/id/petaj5/auto/*.java
(cd build/auto && jar cf classes.jar -C classes .)
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 31 --lib "$JAR" --output build/auto build/auto/classes.jar
(cd build/auto && zip -q base.apk classes.dex)
"$BT/zipalign" -f 4 build/auto/base.apk build/auto/aligned.apk
"$BT/apksigner" sign --ks "$KEY" --ks-pass pass:android --out ke-android-auto.apk build/auto/aligned.apk
rm -f ke-android-auto.apk.idsig
"$BT/apksigner" verify ke-android-auto.apk
rm -rf build && ls -l split-j5.apk ke-android-auto.apk
