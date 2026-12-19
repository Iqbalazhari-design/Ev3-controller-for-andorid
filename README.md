# EV3 Remote (versi modern)

Remote control LEGO Mindstorms EV3 lewat Bluetooth, dibuat ulang dari aplikasi
**RemotEV3 v1.0** (`tanas.ca.ev3controller`) supaya jalan di Android terbaru.

* Berjalan di **Android 5.0 sampai Android 16** (minSdk 21, targetSdk 36).
* Tanpa library tambahan, hanya Android SDK. Kode Java.

## Fitur (sama seperti aplikasi lama)

* **Joystick** untuk 2 motor penggerak (tank drive): geser ke atas = maju,
  ke kiri/kanan = belok. Lepas jari = berhenti.
* **2 slider** untuk motor tambahan (misalnya lengan atau capit). Opsi **Tetap**
  membuat slider tidak kembali ke tengah saat jari dilepas.
* Pilih port motor **A/B/C/D**, dan opsi **Balik** untuk motor yang terpasang terbalik.
* **Kemudi dengan memiringkan HP** (sensor orientasi).
* Pengaturan disimpan otomatis.

## Yang diperbaiki untuk Android baru

| Masalah di aplikasi lama | Perbaikan |
|---|---|
| `targetSdk 21`: Android 14+ menolak instalasi | `targetSdk 36` (Android 16) |
| Tidak ada izin `BLUETOOTH_CONNECT`: Android 12+ crash / daftar EV3 kosong | Izin diminta saat dibutuhkan ("Perangkat di sekitar") |
| `BluetoothAdapter.enable()` tidak berfungsi lagi di Android 13+ | Memakai dialog sistem "Nyalakan Bluetooth?" |
| Koneksi Bluetooth di thread UI (aplikasi bisa macet / "Not responding") | Koneksi & pengiriman di thread latar |
| Koneksi putus tiap layar diputar | Koneksi tetap hidup saat rotasi |
| Joystick digeser cepat = EV3 kebanjiran paket | Paket digabung, hanya nilai terbaru yang dikirim |
| Tampilan tertutup status bar di Android 15+ (edge-to-edge) | Padding otomatis mengikuti system bar |
| Beberapa HP gagal konek ke EV3 | Mencoba 3 cara membuka soket RFCOMM |

Protokol ke EV3 sama persis dengan aplikasi lama (EV3 Direct Command, tanpa balasan),
jadi tidak perlu program apa pun di EV3, cukup nyalakan EV3 dan aktifkan Bluetooth-nya.

## Cara mendapatkan APK

### Cara 1: GitHub (tanpa install apa-apa)
1. Buat repository baru di GitHub, lalu upload seluruh isi folder ini.
2. Buka tab **Actions** dan tunggu workflow **Build APK** selesai (±3–5 menit).
3. Klik hasil build-nya, lalu unduh **EV3Remote-apk** di bagian *Artifacts*
   (file .zip yang berisi `app-debug.apk`).

### Cara 2: Android Studio
1. Buka Android Studio, pilih **Open**, lalu pilih folder ini.
2. Tunggu Gradle sync selesai, lalu pilih **Build > Build App Bundle(s) / APK(s) > Build APK(s)**.
3. APK ada di `app/build/outputs/apk/debug/app-debug.apk`.

## Cara pakai
1. Nyalakan EV3, buka **Settings > Bluetooth** di layar EV3, centang *Bluetooth* dan *Visibility*.
2. Di HP, pair dengan EV3 lewat Pengaturan Bluetooth (PIN default **1234**).
3. Buka aplikasi, izinkan **Perangkat di sekitar**, lalu pilih EV3 dan port motor di Pengaturan.
4. Tekan **OK**. EV3 akan berbunyi "beep" tanda sudah terhubung.

Catatan: aplikasi lama memakai package name berbeda, jadi dua-duanya bisa terpasang bersamaan.
