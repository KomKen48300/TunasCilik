#!/usr/bin/env bash
set -euo pipefail

# Skrip 1-arahan untuk menerbitkan kemaskini OTA TunasCilik ke semua peranti Android
# Penggunaan:
#   ./publish_ota.sh "1.1.1" "Tambah 2 permainan baharu dan baiki paparan"

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
NEW_VER_NAME="${1:-}"
NOTES="${2:-Kemaskini baharu TunasCilik}"
SOURCE_HTML="/home/antigravity/Tenang_Belajar.html"

if [ -f "${SOURCE_HTML}" ]; then
  cp "${SOURCE_HTML}" "${PROJECT_DIR}/assets/index.html"
fi

python3 - "${PROJECT_DIR}" "${NEW_VER_NAME}" "${NOTES}" <<'PY'
import sys, os, json, hashlib

proj, vname_arg, notes = sys.argv[1], sys.argv[2], sys.argv[3]
ota_file = os.path.join(proj, "ota", "version.json")
old = json.load(open(ota_file, "r", encoding="utf-8")) if os.path.isfile(ota_file) else {"otaVersion": 2, "versionName": "1.1.0"}

new_ota_ver = int(old.get("otaVersion", 2)) + 1
if vname_arg:
    new_vname = vname_arg
else:
    parts = str(old.get("versionName", "1.1.0")).split(".")
    if len(parts) == 3 and parts[2].isdigit():
        parts[2] = str(int(parts[2]) + 1)
        new_vname = ".".join(parts)
    else:
        new_vname = f"1.1.{new_ota_ver}"

html_path = os.path.join(proj, "assets", "index.html")
sha = hashlib.sha256(open(html_path, "rb").read()).hexdigest()

sounds_dir = os.path.join(proj, "assets", "sounds")
sounds = sorted(
    os.path.splitext(f)[0]
    for f in os.listdir(sounds_dir)
    if f.endswith(".mp3")
) if os.path.isdir(sounds_dir) else []

data = {
    "otaVersion": new_ota_ver,
    "versionName": new_vname,
    "htmlUrl": "https://raw.githubusercontent.com/KomKen48300/TunasCilik/main/assets/index.html",
    "htmlSha256": sha,
    "soundsBaseUrl": "https://raw.githubusercontent.com/KomKen48300/TunasCilik/main/assets/sounds/",
    "sounds": sounds,
    "notes": notes,
}
with open(ota_file, "w", encoding="utf-8") as f:
    json.dump(data, f, indent=2, ensure_ascii=False)
    f.write("\n")

print(f"OTA_BUMPED: otaVersion={new_ota_ver} versionName={new_vname} sha256={sha[:12]}...")
PY

cd "${PROJECT_DIR}"
git add assets/index.html assets/sounds ota/version.json
git commit -m "OTA update: ${NOTES}"
git push origin main
echo "==> SIAP! Semua tablet & telefon Android TunasCilik akan memuat turun kemaskini secara automatik apabila disambung ke Internet."
