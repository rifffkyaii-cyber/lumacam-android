# Ringkasan build APK di GitHub dari Termux

1. Unzip project di Termux.
2. Install `git` dan `gh`, lalu lakukan `gh auth login`.
3. Jalankan `./termux-publish.sh lumacam-android` dari root folder project.
4. Buka repository GitHub → Actions → Android APK Build.
5. Setelah proses sukses, unduh artifact `lumacam-debug-apk`.

Workflow build hanya membuat APK debug. APK belum ditandatangani sebagai rilis produksi.
