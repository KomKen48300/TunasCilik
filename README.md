# 🌱 TunasCilik — Aplikasi Pendidikan Mesra Kanak-Kanak & Fokus Autisme (Android)

**TunasCilik** ialah aplikasi Android mesra kanak-kanak (**Offline-First + Auto-Kemaskini OTA**) untuk **Android Tablet dan Telefon Pintar** (Android 7.0+ / API 24 ke atas).

## Ciri Utama (v1.1.0)
- **98 Aktiviti & Permainan Pendidikan** (3 aktiviti teras + 95 permainan dalam Hab Permainan):
  - **Umur 1–3 Tahun**: 16 permainan asas deria, warna, bentuk dan bunyi.
  - **Umur 4–5 Tahun**: 28 permainan pra-membaca, mengira, logik dan kreativiti.
  - **Umur 6–7 Tahun**: 21 permainan cabaran minda, matematik, perkataan dan memori.
  - **Fokus Autisme (30 Permainan 100% Visual Tanpa Membaca)**: direka khas untuk kanak-kanak autisme prabaca, termasuk terapi carakerja (OT), motor halus, sensori, regulasi emosi dan komunikasi visual — dengan misi berbeza tanpa ulangan merentasi 4 tahap kesukaran (*Mudah, Sederhana, Susah, Mahir*).
- **16 Rakaman Bunyi Binatang Sebenar (`AndroidAudio`)**: suara kucing, anjing, lembu, ayam, itik, kambing, katak, singa, gajah, burung, monyet, ular, harimau, burung hantu, lebah dan lumba-lumba sebenar (bukan lagi suara robot TTS membaca ejaan).
- **Offline-First + Auto-Kemaskini OTA**:
  - Berfungsi **100% luar talian** pada bila-bila masa.
  - Apabila ada sambungan Internet, aplikasi menyemak [`ota/version.json`](ota/version.json) secara senyap, mengesahkan integriti **SHA-256**, dan memuat turun kemaskini HTML serta audio baharu secara automatik ke semua tablet & telefon tanpa perlu pasang semula APK!
- **Sokongan Tablet & Mudah Alih**: susun atur responsif, kawalan sentuhan besar, skrin kekal aktif semasa bermain, suara Bahasa Melayu natif (`AndroidTTS`), dan navigasi butang *Back* mesra kanak-kanak.

## Cara Memasang APK pada Android Tablet / Telefon
1. Muat turun fail [`dist/TunasCilik.apk`](dist/TunasCilik.apk).
2. Buka fail APK pada peranti Android anda.
3. Jika diminta, aktifkan **"Install unknown apps" / "Benarkan daripada sumber ini"**.
4. Ketik **Pasang (Install)** dan buka **🌱 TunasCilik**!

## Cara Menerbitkan Kemaskini Automatik (OTA) Tanpa Pasang Semula APK
Apabila anda membuat perubahan pada permainan dalam `assets/index.html` atau menambah audio baharu dalam `assets/sounds/`:

```bash
chmod +x publish_ota.sh
./publish_ota.sh "1.1.1" "Tambah permainan baharu"
```

Skrip ini menaikkan `otaVersion`, mengira semakan SHA-256 baharu, dan menolak (*push*) ke GitHub. Semua peranti Android yang sudah memasang `TunasCilik v1.1.0+` akan menerima kemaskini secara automatik apabila disambung ke Internet (atau melalui **⚙️ Tetapan → Kemaskini Automatik → Semak**).

## Cara Membina Semula APK daripada Kod Sumber
Memerlukan JDK 11+ dan Android SDK (`platforms/android-35`, `build-tools/35.0.0`):

```bash
chmod +x build_apk.sh
./build_apk.sh
```
