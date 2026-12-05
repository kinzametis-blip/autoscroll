# AutoScroll

AutoScroll v1.0.0 mengubah perintah suara menjadi satu swipe vertikal di feed TikTok. Pengenalan suara berjalan offline dan model sudah terbundel di APK. TikTok tetap dapat membutuhkan koneksi internet untuk memuat video.

## Instal di HP

1. Di [Actions](https://github.com/kinzametis-blip/autoscroll/actions), buka run **Android APK** yang hijau. Unduh **AutoScroll-v1.0.0-debug** di bagian **Artifacts**. GitHub dapat meminta login. Ekstrak ZIP di aplikasi File Manager, lalu ketuk APK. Jika diberi tautan APK langsung, ketuk berkas APK tersebut.
2. Izinkan sumber yang membuka APK untuk memasang aplikasi, jika diminta Android. Gunakan APK dari run yang benar. Bila HP menyediakan alat SHA-256, cocokkan hash APK dengan berkas `SHA256SUMS`.
3. Buka AutoScroll. Baca penjelasan izin, aktifkan **Aksesibilitas** lewat Setelan Android, lalu izinkan **Mikrofon** dan **Notifikasi**. Jika aksesibilitas terkunci karena sideload, lihat [panduan](docs/TROUBLESHOOTING.md).
4. Tekan **Mulai**. Tunggu status **Mikrofon aktif · Buka feed TikTok**, lalu tekan **Buka TikTok**. Di feed, ucapkan satu perintah per jeda alami.

| Ucapan | Aksi |
| --- | --- |
| `next`, `lanjut`, `berikutnya` | Swipe ke video berikutnya |
| `previous`, `sebelumnya`, `back` | Swipe ke video sebelumnya |
| `stop listening`, `berhenti mendengarkan` | Hentikan sesi dan lepaskan mikrofon |

**Tes suara** menampilkan kategori perintah di dashboard tanpa swipe. Build debug juga punya **Feed uji lokal** untuk menghitung swipe aktual tanpa TikTok. Tekan **Hentikan** dari dashboard atau notifikasi. Sesi berakhir saat layar mati. Mikrofon ditutup saat Anda berpindah ke aplikasi lain dan dapat dibuka lagi setelah Anda kembali ke feed yang valid.

## Build dan pemeriksaan

Pakai JDK 17, Android SDK Platform 36, Build Tools 36.0.0, serta Bash dan alat verifikasi Linux. Gradle Wrapper menarik distribusi Gradle 8.13 yang diverifikasi dengan SHA-256. GitHub Actions menyiapkan aset dan mengunggah APK debug serta hash. Untuk menjalankan langkah yang sama dari checkout Linux:

```bash
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
bash scripts/verify-apk.sh app/build/outputs/apk/debug/app-debug.apk
```

APK debug ditandatangani sertifikat debug dari mesin build. Android dapat menolak upgrade dari APK bersertifikat lain. Copot build lama jika Anda ingin memasang build baru dengan sertifikat berbeda. Tindakan itu menghapus pengaturan AutoScroll.

## Batas penggunaan

- Gunakan di feed video TikTok. Halaman komentar/profil yang tetap berada di jendela TikTok bisa ikut menerima swipe.
- Speaker TikTok dapat menghasilkan kata perintah yang valid. Gunakan earphone jika ini terjadi.
- Ucapkan satu perintah, beri jeda, lalu ucapkan perintah berikutnya. Dua kata dalam satu segmen hasil ASR akan ditolak jika transkripnya bukan alias persis.
- Android dan XOS dapat menghentikan proses. Mulai lagi dari dashboard secara sadar. Lihat [hasil pengujian](docs/TEST_REPORT.md), [privasi](docs/PRIVACY.md), dan [troubleshooting](docs/TROUBLESHOOTING.md).
