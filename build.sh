#!/usr/bin/env bash
# Budowanie MicroGeek Czat: APK (instalacja ręczna) i AAB (Google Play).
# Klucz podpisu NIE jest częścią repozytorium. Podaj własne hasło:
#   KEYSTORE_PASSWORD='...' ./build.sh
# Opcjonalnie: KEYSTORE_FILE, KEY_ALIAS, ANDROID_HOME, BUNDLETOOL_JAR.
# Bez bundletool.jar skrypt zbuduje tylko APK i powie o tym wprost.
set -euo pipefail
export ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk}
[ -x "$HOME/jdk/bin/javac" ] && export PATH="$HOME/jdk/bin:$PATH"
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -n1)
APK="Microgeekczat_${VERSION}.apk"
AAB="Microgeekczat_${VERSION}.aab"
# Najnowsze dostępne build-tools i platforma; manifest deklaruje targetSdk 36,
# a kod nie używa API nowszych niż platforma kompilacji.
BT=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -n1)
PLATFORM=$(ls "$ANDROID_HOME"/platforms/*/android.jar | sort -V | tail -n1)
echo "build-tools: $BT  platforma: $PLATFORM"
KEYSTORE_FILE=${KEYSTORE_FILE:-keystore.jks}
KEY_ALIAS=${KEY_ALIAS:-microgeekczat}
if [ -z "${KEYSTORE_PASSWORD:-}" ]; then
  echo "Ustaw KEYSTORE_PASSWORD (hasło do własnego klucza podpisu)." >&2; exit 1
fi
rm -rf build && mkdir -p build/gen build/classes build/dex build/module
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" --manifest AndroidManifest.xml \
  -R build/res.zip --java build/gen --auto-add-overlay
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$PLATFORM:$BT/core-lambda-stubs.jar" -d build/classes @build/sources.txt
find build/classes -name '*.class' > build/classes.txt
"$BT/d8" --lib "$PLATFORM" --min-api 21 --output build/dex @build/classes.txt
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q -u ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
if [ ! -f "$KEYSTORE_FILE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE_FILE" -storepass "$KEYSTORE_PASSWORD" \
    -keypass "$KEYSTORE_PASSWORD" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 \
    -validity 10950 -dname "CN=MicroGeek Czat (wlasny build), O=MicroGeek, C=PL" >/dev/null 2>&1
  echo "Utworzono nowy klucz: $KEYSTORE_FILE (nie udostępniaj go publicznie)"
fi
"$BT/apksigner" sign --ks "$KEYSTORE_FILE" --ks-pass "pass:$KEYSTORE_PASSWORD" \
  --key-pass "pass:$KEYSTORE_PASSWORD" --ks-key-alias "$KEY_ALIAS" \
  --out "$APK" build/aligned.apk
"$BT/apksigner" verify "$APK" && ls -lh "$APK"
# AAB dla Google Play: zasoby w formacie proto + bundletool.
BUNDLETOOL_JAR=${BUNDLETOOL_JAR:-$HOME/workspace/tools/bundletool.jar}
if [ -f "$BUNDLETOOL_JAR" ]; then
  "$BT/aapt2" link --proto-format -o build/module/proto.zip -I "$PLATFORM" \
    --manifest AndroidManifest.xml -R build/res.zip --auto-add-overlay
  # bundletool wymaga układu modułu: manifest/, res/, resources.pb, dex/
  mkdir -p build/module/unpacked/manifest build/module/unpacked/dex
  (cd build/module/unpacked && unzip -q ../proto.zip \
     && mv AndroidManifest.xml manifest/AndroidManifest.xml)
  cp build/dex/classes.dex build/module/unpacked/dex/
  (cd build/module/unpacked && zip -qr ../base.zip manifest res resources.pb dex)
  java -jar "$BUNDLETOOL_JAR" build-bundle --modules=build/module/base.zip \
    --output=build/unsigned.aab --overwrite
  jarsigner -keystore "$KEYSTORE_FILE" -storepass "$KEYSTORE_PASSWORD" \
    -keypass "$KEYSTORE_PASSWORD" -signedjar "$AAB" build/unsigned.aab "$KEY_ALIAS" >/dev/null
  java -jar "$BUNDLETOOL_JAR" validate --bundle="$AAB" >/dev/null && ls -lh "$AAB"
else
  echo "Brak bundletool.jar ($BUNDLETOOL_JAR) — zbudowano tylko APK, bez AAB." >&2
fi
