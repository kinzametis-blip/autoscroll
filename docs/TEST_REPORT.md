# Laporan uji AutoScroll 1.0.0

## Hasil

| Pemeriksaan | Status | Bukti atau alasan |
| --- | --- | --- |
| Tes JVM | PASS | 13 tes Gradle lulus. Mencakup 8 alias, ujaran biasa, deduplikasi final, cooldown, TTL, sesi kedaluwarsa, prioritas Stop, antrean, retry, guard jendela, dan arah koordinat. |
| Uji engine Linux dengan audio sintetis | PASS | 18/18 kasus. Seluruh alias, dua pasangan dengan jeda 750 ms, ujaran biasa, satu ujaran “next next”, senyap, dan white noise. |
| Android Lint | PASS | Tidak ada error. Ada satu warning qualifier pada resource ikon adaptif. |
| Build dan pemeriksaan APK lokal | PASS | `assembleDebug` sukses. Signature v2 debug, versi 1.0.0/1, package benar, ARM64/x86_64, ZIP 16 KB, semua segmen ELF LOAD 16 KB, tanpa izin INTERNET. |
| CI awal | FAIL | Runner Ubuntu 26.04 memilih image tanpa `sdkmanager`. Workflow berikutnya memakai Ubuntu 24.04 dan setup SDK eksplisit. [Run awal](https://github.com/kinzametis-blip/autoscroll/actions/runs/47513390651) |
| CI perbaikan | PASS | GitHub Actions menyelesaikan unit test, lint, build, dan verifikasi APK. [Run artefak yang dibagikan](https://github.com/kinzametis-blip/autoscroll/actions/runs/47513748445) · [Run setelah pembaruan workflow emulator](https://github.com/kinzametis-blip/autoscroll/actions/runs/47516579759) |
| Build APK instrumentation | PASS | `:app:assembleDebugAndroidTest` menghasilkan APK pengujian terpisah. |
| Uji emulator awal | FAIL | Emulator software lokal menolak pemasangan sebelum boot selesai, lalu layanan instalasi terputus saat mengirim APK. Run QA pertama tidak menemukan konfigurasi AVD. Pakai direktori dan konfigurasi AVD eksplisit pada run berikutnya. [Run QA awal](https://github.com/kinzametis-blip/autoscroll/actions/runs/47515682195) |
| Instalasi dan launch emulator | PASS | APK persis dari run build `47513748445` lolos `sha256sum`, terpasang pada emulator Android 16 x86_64, dan `am start -W` menampilkan `Status: ok` serta `MainActivity`. [Run QA](https://github.com/kinzametis-blip/autoscroll/actions/runs/47516571330) |
| Instrumentation offline Android 16 | PASS | Dua tes pada build debug dari kode aplikasi yang sama lulus dalam mode pesawat. Engine membuka kedua model, menolak senyap, dan mengenali PCM sintetis “next” lalu “sebelumnya”. [Run QA](https://github.com/kinzametis-blip/autoscroll/actions/runs/47516571330) |
| Instalasi atau instrumentation Android 13–15 dan ARM64 fisik | NOT RUN | Verifikasi ARM64 dilakukan pada berkas ELF dan kemasan APK. Pengujian runtime Android dilakukan pada emulator x86_64 API 36. |
| Tes microphone foreground service dengan stream PCM asli | NOT RUN | Perlu perangkat dengan mikrofon, izin, dan aplikasi target. |
| TikTok asli, permission revoke, Stop dari notifikasi, screen lock XOS, Bluetooth | NOT RUN | Perlu perangkat fisik dan TikTok resmi. |
| Audio TikTok mengucapkan kata perintah, speaker 25/50/75%, serta soak 30–60 menit | NOT RUN | Audio sintetis di Linux tidak mengukur isolasi speaker atau perilaku sistem pada HP. |

Model yang diuji adalah sherpa-onnx Android 1.12.31, Whisper Tiny multilingual INT8, Dolphin Base CTC INT8 (fallback Indonesia), dan Silero VAD. Pada spike awal, Whisper Tiny sendiri melewatkan beberapa kata pendek. Versi akhir memakai satu keputusan exact per segmen dan hanya mengaktifkan fallback untuk alias Indonesia. APK GitHub Actions berukuran **265.148.287 byte**. SHA-256 APK yang diekstrak dan diperiksa ulang adalah `45fa256339bc6c4f9dcff53884b372928c09992316305c52e28c8e855bc57029`. APK memakai sertifikat debug dari runner. [ZIP dan laporan CI](https://github.com/kinzametis-blip/autoscroll/actions/runs/47513748445#artifacts)

## Reproduksi uji suara

Fixture instrumentation `bilingual-pair.pcm` berisi «next» dari FFmpeg flite/slt dan «sebelumnya» dari Piper `id_ID-news_tts-medium`, dipisahkan senyap 750 ms. File PCM mono 16 kHz ini hanya masuk APK pengujian.

Untuk mengulang 18 kasus di Linux, siapkan aset melalui `bash scripts/prepare-assets.sh`. Gunakan Python dengan `sherpa-onnx==1.12.31`, NumPy, Piper TTS, dan FFmpeg dengan filter flite. Ambil model Piper dari [koleksi resmi piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/main/id/id_ID/news_tts/medium).

```bash
python scripts/test-speech.py --fixtures /tmp/autoscroll-fixtures \
  --piper-model /path/to/id_ID-news_tts-medium.onnx
```

Klip TTS baru dapat berbeda karena generator sintetis. Waktu inferensi Linux hanya mengukur model host setelah VAD. Target p95 akhir ucapan ke awal swipe di Android adalah 1,5 detik. Latensi Android, akurasi pengguna, RAM PSS, suhu, baterai, dan soak test belum diukur.

## Uji singkat di HP

1. Mulai dengan **Tes suara**. Coba “next”, “lanjut”, “sebelumnya”, dan “berhenti mendengarkan”. Periksa kategori dan indikator mikrofon.
2. Jalankan sesi normal dan buka feed TikTok. Ulangi tiap alias dengan jeda alami. Hitung gerakan yang benar, gerakan ganda, dan miss.
3. Pindah aplikasi, buka keyboard atau notification shade, lalu coba ucapkan perintah. Ulangi dengan layar terkunci. Periksa tidak ada swipe di luar feed.
4. Tekan **Hentikan** dari notifikasi. Pastikan indikator mikrofon berhenti. Setelah itu uji lagi dengan earphone, speaker, dan mode pesawat memakai **Feed uji lokal** debug.
