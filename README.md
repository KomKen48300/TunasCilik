# 🌱 TunasCilik — Aplikasi Pendidikan Mesra Kanak-Kanak & Fokus Autisme (Android)

**TunasCilik** ialah aplikasi Android luar talian (*100% offline*) yang mesra kanak-kanak untuk **Android Tablet dan Telefon Pintar** (Android 7.0+ / API 24 ke atas).

## Ciri Utama
- **98 Aktiviti & Permainan Pendidikan** (3 aktiviti teras + 95 permainan dalam Hab Permainan):
  - **Umur 1–3 Tahun**: 16 permainan asas deria, warna, bentuk dan bunyi.
  - **Umur 4–5 Tahun**: 28 permainan pra-membaca, mengira, logik dan kreativiti.
  - **Umur 6–7 Tahun**: 21 permainan cabaran minda, matematik, perkataan dan memori.
  - **Fokus Autisme (30 Permainan 100% Visual Tanpa Membaca)**: direka khas untuk kanak-kanak autisme prabaca, termasuk terapi carakerja (OT), motor halus, sensori, regulasi emosi dan komunikasi visual — dengan misi berbeza tanpa ulangan merentasi 4 tahap kesukaran (*Mudah, Sederhana, Susah, Mahir*).
- **100% Luar Talian & Privasi Terjamin**: tiada kebenaran Internet, tiada iklan, tiada penjejakan.
- **Sokongan Tablet & Mudah Alih**: susun atur responsif, kawalan sentuhan besar, skrin kekal aktif semasa bermain, dan navigasi butang *Back* mesra kanak-kanak (tekan dua kali untuk keluar).
- **Suara Bahasa Melayu Natif (`AndroidTTS`)**: menggunakan enjin *Text-to-Speech* Android (`ms-MY`) secara terus di dalam WebView.

## Cara Memasang APK pada Android Tablet / Telefon
1. Muat turun fail [`dist/TunasCilik.apk`](dist/TunasCilik.apk).
2. Buka fail APK pada peranti Android anda.
3. Jika diminta, aktifkan **"Install unknown apps" / "Pasang aplikasi daripada sumber tidak diketahui"** untuk pelayar atau pengurus fail anda.
4. Ketik **Pasang (Install)** dan buka **TunasCilik**!

## Cara Membina Semula APK daripada Kod Sumber
Memerlukan JDK 11+ dan Android SDK (`platforms/android-35`, `build-tools/35.0.0`):

```bash
chmod +x build_apk.sh
./build_apk.sh
```

Fail APK bertandatangan akan dijana di `dist/TunasCilik.apk`.
