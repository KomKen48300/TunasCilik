#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK_DIR="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="${SDK_DIR}/build-tools/35.0.0"
PLATFORM_JAR="${SDK_DIR}/platforms/android-35/android.jar"
KEYSTORE_DIR="${HOME}/.android"
KEYSTORE_FILE="${KEYSTORE_DIR}/tunascilik_release.jks"
KEY_ALIAS="tunascilik"
KEY_PASS="${TUNASCILIK_KEY_PASS:-tunascilik2026}"

SOURCE_HTML="/home/antigravity/Tenang_Belajar.html"
OUT_APK_ROOT="/home/antigravity/TunasCilik.apk"
OUT_APK_DIST="${PROJECT_DIR}/dist/TunasCilik.apk"

echo "==> [1/6] Menyegerakkan aset HTML TunasCilik..."
mkdir -p "${PROJECT_DIR}/assets" "${PROJECT_DIR}/build/gen" "${PROJECT_DIR}/build/classes" "${PROJECT_DIR}/build/dex" "${PROJECT_DIR}/dist"
if [ -f "${SOURCE_HTML}" ]; then
  cp "${SOURCE_HTML}" "${PROJECT_DIR}/assets/index.html"
fi
if [ ! -f "${PROJECT_DIR}/assets/index.html" ]; then
  echo "RALAT: ${PROJECT_DIR}/assets/index.html tidak ditemui." >&2
  exit 1
fi

echo "==> [2/6] Mengkompilasi sumber Android (aapt2 compile & link)..."
rm -rf "${PROJECT_DIR}/build"
mkdir -p "${PROJECT_DIR}/build/gen" "${PROJECT_DIR}/build/classes" "${PROJECT_DIR}/build/dex"

"${BUILD_TOOLS}/aapt2" compile --dir "${PROJECT_DIR}/res" -o "${PROJECT_DIR}/build/res.zip"
"${BUILD_TOOLS}/aapt2" link \
  -I "${PLATFORM_JAR}" \
  --manifest "${PROJECT_DIR}/AndroidManifest.xml" \
  -A "${PROJECT_DIR}/assets" \
  --java "${PROJECT_DIR}/build/gen" \
  -o "${PROJECT_DIR}/build/unaligned.apk" \
  "${PROJECT_DIR}/build/res.zip" \
  --auto-add-overlay

echo "==> [3/6] Mengkompilasi Java -> bytecode -> DEX (javac & d8)..."
JAVA_FILES=$(find "${PROJECT_DIR}/build/gen" "${PROJECT_DIR}/src" -name '*.java')
javac --release 11 -cp "${PLATFORM_JAR}" -d "${PROJECT_DIR}/build/classes" ${JAVA_FILES}

CLASS_FILES=$(find "${PROJECT_DIR}/build/classes" -name '*.class')
"${BUILD_TOOLS}/d8" \
  --min-api 24 \
  --lib "${PLATFORM_JAR}" \
  --output "${PROJECT_DIR}/build/dex" \
  ${CLASS_FILES}

echo "==> [4/6] Membungkus classes.dex ke dalam APK & zipalign..."
python3 - "${PROJECT_DIR}/build/unaligned.apk" "${PROJECT_DIR}/build/dex/classes.dex" <<'PY'
import sys, zipfile
apk_path, dex_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk_path, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write(dex_path, "classes.dex")
PY

"${BUILD_TOOLS}/zipalign" -f -p 4 "${PROJECT_DIR}/build/unaligned.apk" "${PROJECT_DIR}/build/aligned.apk"

echo "==> [5/6] Menyediakan sijil tandatangan PKCS12..."
mkdir -p "${KEYSTORE_DIR}"
if [ ! -f "${KEYSTORE_FILE}" ]; then
  keytool -genkeypair -v \
    -keystore "${KEYSTORE_FILE}" \
    -storetype PKCS12 \
    -alias "${KEY_ALIAS}" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass "${KEY_PASS}" \
    -keypass "${KEY_PASS}" \
    -dname "CN=TunasCilik, OU=Pendidikan, O=TunasCilik, L=Kuala Lumpur, S=WP Kuala Lumpur, C=MY"
fi

echo "==> [6/6] Menandatangani APK (v1 + v2 + v3)..."
"${BUILD_TOOLS}/apksigner" sign \
  --ks "${KEYSTORE_FILE}" \
  --ks-key-alias "${KEY_ALIAS}" \
  --ks-pass "pass:${KEY_PASS}" \
  --key-pass "pass:${KEY_PASS}" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "${OUT_APK_DIST}" \
  "${PROJECT_DIR}/build/aligned.apk"

cp "${OUT_APK_DIST}" "${OUT_APK_ROOT}"
echo "==> SIAP! APK dijana di: ${OUT_APK_DIST} dan ${OUT_APK_ROOT}"
ls -lh "${OUT_APK_DIST}"
