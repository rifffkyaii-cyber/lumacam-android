# LumaCam — Android Camera

LumaCam adalah proyek aplikasi kamera Android native berbasis CameraX. Aplikasi memakai kamera perangkat langsung; ini bukan halaman kamera browser.

## Fitur pada source ini

- Mode FOTO, POTRET, VIDEO, SINEMATIK, dan LIVE.
- Kamera depan/belakang.
- Flash OFF/AUTO/ON.
- Fokus otomatis dengan mengetuk area pratinjau.
- Zoom dengan gerakan pinch/cubit.
- Pilihan efek Normal, Vivid, Warm, Mono, dan Cool. Filter diterapkan ke foto yang disimpan. Warna pratinjau diberi overlay untuk membantu melihat gaya filter.
- Preset rekaman 480p, 720p, dan 1080p.
- Pilihan permintaan 30/60/120 FPS menggunakan rentang FPS kamera jika tersedia.
- Foto disimpan ke `Pictures/LumaCam`; video disimpan ke `Movies/LumaCam`.
- Live Photo menyimpan satu foto dan satu klip MP4 singkat secara terpisah.
- Mode Potret mencoba memakai ekstensi Bokeh kamera. Jika perangkat tidak menyediakan Bokeh, aplikasi kembali ke foto biasa dan memberi pemberitahuan.

## Batas kemampuan perangkat

Kualitas foto ditentukan sensor dan pemrosesan kamera HP. Preset video 1080p adalah preset standar terdekat untuk permintaan sekitar 1048 piksel; 1048 bukan preset video Android yang universal. 60/120 FPS hanya dapat direkam jika kamera dan kombinasi resolusi mendukungnya. Aplikasi meminta FPS yang dipilih melalui Camera2, tetapi hasil akhir tetap mengikuti dukungan HAL kamera/perangkat.

Filter warna disimpan pada foto. Pada versi awal ini, overlay filter pratinjau tidak diproses ke file video. Mode Live menyimpan foto dan klip MP4 pasangan secara terpisah, bukan satu file Motion Photo gabungan.

Minimum Android 10 (API 29). Video bisa direkam tanpa suara jika izin mikrofon ditolak.

## Build otomatis lewat GitHub Actions

Repository ini sudah berisi workflow `.github/workflows/android.yml`. Setelah source masuk ke branch `main`, GitHub Actions menjalankan build dan mengunggah artifact bernama `lumacam-debug-apk`.

Build menggunakan JDK 17, Gradle 9.6.0, Android Gradle Plugin 9.5.3, Kotlin 2.4.10, dan CameraX 1.7.0.

### Termux — Sesi 1: siapkan dan upload ke GitHub

Simpan lalu ekstrak ZIP proyek sehingga folder `LumaCam` berisi `settings.gradle.kts`, `app/`, dan `termux-publish.sh`.

```bash
pkg update -y
pkg install git gh unzip -y
termux-setup-storage
cd ~
unzip /sdcard/Download/LumaCam-Android-Project.zip
cd ~/LumaCam
gh auth login
./termux-publish.sh lumacam-android
```

Saat `gh auth login`, ikuti otorisasi GitHub yang dibuka. Script membuat repository publik bernama `lumacam-android`, lalu mengirim source ke branch `main`. Nama repository boleh diganti pada argumen terakhir script.

### Sesi 2: pantau build APK

```bash
cd ~/LumaCam
gh run list --limit 5
gh run watch
gh run download -n lumacam-debug-apk -D ~/LumaCam/apk-output
```

Tunggu sampai run berstatus sukses (`✓`). APK akan tersimpan di `~/LumaCam/apk-output/app-debug.apk`.

### Sesi 3: pindahkan APK ke folder Download

```bash
mkdir -p ~/storage/downloads
cp ~/LumaCam/apk-output/app-debug.apk ~/storage/downloads/LumaCam.apk
```

Buka aplikasi File/Download Android, pilih `LumaCam.apk`, lalu izinkan pemasangan aplikasi dari sumber tersebut bila Android memintanya.

## Build manual

Buka proyek di Android Studio dengan JDK 17 dan Android SDK platform 36, lalu jalankan:

```bash
gradle :app:assembleDebug
```

APK debug akan berada di `app/build/outputs/apk/debug/app-debug.apk`.

## Catatan pengembangan

Ini adalah source awal yang disiapkan untuk build GitHub Actions. Build pertama harus diperiksa pada GitHub Actions dan diuji langsung pada HP Android karena perilaku Bokeh, flash, resolusi, dan frame rate berbeda-beda menurut model perangkat.
