#!/usr/bin/env bash
# Budowanie MicroGeek Czat ze źródeł.
#
# Ta paczka celowo NIE zawiera klucza podpisu oficjalnego APK.
# Zbuduj aplikację własnym kluczem:
#
#   export KEYSTORE_PASSWORD='twoje-haslo-do-wlasnego-klucza'
#   ./build.sh
#
# Jeśli plik klucza (domyślnie ./keystore.jks) nie istnieje, skrypt
# wygeneruje nowy klucz chroniony hasłem z KEYSTORE_PASSWORD.
# Jeśli KEYSTORE_PASSWORD nie jest ustawione, skrypt zapyta o hasło
# w terminalu (hasło nie będzie widoczne podczas wpisywania).
#
# Uwaga: APK podpisany własnym kluczem ma inny podpis niż oficjalny,
# więc Android nie zainstaluje go „na wierzch” na oficjalną wersję.
# Trzeba wtedy najpierw odinstalować oficjalną aplikację. To normalne
# zachowanie Androida, a nie błąd.
#
# Opcjonalne zmienne:
#   ANDROID_HOME       ścieżka do Android SDK (domyślnie ~/android-sdk)
#   KEYSTORE_FILE      ścieżka do pliku klucza (domyślnie ./keystore.jks)
#   KEY_ALIAS          alias klucza (domyślnie microgeekczat)
#   KEYSTORE_PASSWORD  hasło do pliku klucza i do klucza
set -euo pipefail
export ANDROID_HOME=${ANDROID_HOME:-$HOME/android-sdk}
if ! command -v javac >/dev/null 2>&1 && [ -x "$HOME/jdk/bin/javac" ]; then
  export PATH="$HOME/jdk/bin:$PATH"
fi
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -n 1)
OUT="Microgeekczat_${VERSION}.apk"
BT=$ANDROID_HOME/build-tools/34.0.0
PLATFORM=$ANDROID_HOME/platforms/android-34/android.jar
KEYSTORE_FILE=${KEYSTORE_FILE:-keystore.jks}
KEY_ALIAS=${KEY_ALIAS:-microgeekczat}

if [ -z "${KEYSTORE_PASSWORD:-}" ]; then
  if [ -t 0 ]; then
    printf 'Hasło do własnego klucza podpisu: ' >&2
    IFS= read -r -s KEYSTORE_PASSWORD
    printf '\n' >&2
  fi
fi
if [ -z "${KEYSTORE_PASSWORD:-}" ]; then
  echo "Brak hasła do klucza. Ustaw KEYSTORE_PASSWORD albo uruchom skrypt w terminalu." >&2
  echo "Przykład: KEYSTORE_PASSWORD='twoje-haslo' ./build.sh" >&2
  exit 1
fi

rm -rf build && mkdir -p build/gen build/classes build/dex

echo "[1/6] zasoby"
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml -R build/res.zip \
  --java build/gen --auto-add-overlay

echo "[2/6] javac"
find src build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -nowarn -bootclasspath "$PLATFORM:$BT/core-lambda-stubs.jar" \
  -d build/classes @build/sources.txt

echo "[3/6] dex"
find build/classes -name '*.class' > build/classes.txt
$BT/d8 --lib "$PLATFORM" --min-api 21 --output build/dex @build/classes.txt

echo "[4/6] pakowanie"
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q -u ../unsigned.apk classes.dex)

echo "[5/6] zipalign"
$BT/zipalign -f -p 4 build/unsigned.apk build/aligned.apk

echo "[6/6] podpis własnym kluczem"
if [ ! -f "$KEYSTORE_FILE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE_FILE" \
    -storepass "$KEYSTORE_PASSWORD" -keypass "$KEYSTORE_PASSWORD" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=MicroGeek Czat (wlasny build), O=MicroGeek, C=PL" >/dev/null 2>&1
  echo "  utworzono nowy plik klucza: $KEYSTORE_FILE"
  echo "  trzymaj go w bezpiecznym miejscu i nie udostępniaj publicznie"
fi
$BT/apksigner sign --ks "$KEYSTORE_FILE" \
  --ks-pass "pass:$KEYSTORE_PASSWORD" --key-pass "pass:$KEYSTORE_PASSWORD" \
  --ks-key-alias "$KEY_ALIAS" --out "$OUT" build/aligned.apk
$BT/apksigner verify --print-certs "$OUT" | head -3
ls -lh "$OUT"
