# Laporan uji AutoScroll 1.0.0

## Hasil

| Pemeriksaan | Status | Bukti atau alasan |
| --- | --- | --- |
| Tes JVM | PASS | 13 tes Gradle lulus. Mencakup 8 alias, ujaran biasa, deduplikasi final, cooldown, TTL, sesi kedaluwarsa, prioritas Stop, antrean, retry, guard jendela, dan arah koordinat. |
| Uji engine Linux dengan audio sintetis | PASS | 18/18 kasus. Seluruh alias, dua pasangan dengan jeda 750 ms, ujaran biasa, satu ujaran “next next”, senyap, dan white noise. |
| Android Lint | PASS | Tidak ada error fatal. |
| Build dan pemeriksaan APK lokal | PASS | `assembleDebug` sukses. Signature v2 debug, versi 1.0.0/1, package benar, ARM64/x86_64, ZIP 16 KB, semua segmen ELF LOAD 16 KB, tanpa izin INTERNET. |
| CI awal | FAIL | Runner Ubuntu 26.04 memilih image tanpa `sdkmanager`. Workflow berikutnya memakai Ubuntu 24.04 dan setup SDK eksplisit. [Run awal](https://github.com/kinzametis-blip/autoscroll/actions/runs/47513390651) |
| Build APK instrumentation | PASS | `:app:assembleDebugAndroidTest` menghasilkan APK pengujian terpisah. |
| Instalasi dan launch emulator | NOT RUN | Hasil runtime dicatat terpisah dari build. |
| Tes microphone foreground service dengan stream PCM asli | NOT RUN | Perlu perangkat dengan mikrofon, izin, dan aplikasi target. |
| TikTok asli, permission revoke, Stop dari notifikasi, screen lock XOS, Bluetooth | NOT RUN | Perlu perangkat fisik dan TikTok resmi. |
| Audio TikTok mengucapkan kata perintah, speaker 25/50/75%, serta soak 30–60 menit | NOT RUN | Audio sintetis di Linux tidak mengukur isolasi speaker atau perilaku sistem pada HP. |

Model yang diuji adalah sherpa-onnx Android 1.12.31, Whisper Tiny multilingual INT8, Dolphin Base CTC INT8 (fallback Indonesia), dan Silero VAD. Pada spike awal, Whisper Tiny sendiri melewatkan beberapa kata pendek. Versi akhir memakai satu keputusan exact per segmen dan hanya mengaktifkan fallback untuk alias Indonesia. Ukuran APK debug lokal sekitar 254 MiB.

## Reproduksi uji suara

Fixture instrumentation `bilingual-pair.pcm` berisi «next» dari FFmpeg flite/slt dan «sebelumnya» dari Piper `id_ID-news_tts-medium`, dipisahkan senyap 750 ms. File PCM mono 16 kHz ini hanya masuk APK pengujian.

Untuk mengulang 18 kasus di Linux, siapkan aset melalui `bash scripts/prepare-assets.sh`. Gunakan Python dengan `sherpa-onnx==1.12.31`, NumPy, Piper TTS, dan FFmpeg dengan filter flite. Ambil model Piper dari [koleksi resmi piper-voices](https://huggingface.co/rhasspy/piper-voices/tree/main/id/id_ID/news_tts/medium).

```bash
python scripts/test-speech.py --fixtures /tmp/autoscroll-fixtures \
  --piper-model /path/to/id_ID-news_tts-medium.onnx
```

Clips TTS baru dapat berbeda karena generator sintetis. Waktu inferensi Linux hanya mengukur model host setelah VAD. Target p95 akhir ucapan ke awal swipe di Android adalah 1,5 detik. Latensi Android, akurasi pengguna, RAM PSS, suhu, baterai, dan soak test belum diukur.

## Uji singkat di HP

1. Mulai dengan **Tes suara**. Coba “next”, “lanjut”, “sebelumnya”, dan “berhenti mendengarkan”. Periksa kategori dan indikator mikrofon.
2. Jalankan sesi normal dan buka feed TikTok. Ulangi tiap alias dengan jeda alami. Hitung gerakan yang benar, gerakan ganda, dan miss.
3. Pindah aplikasi, buka keyboard atau notification shade, lalu coba ucapkan perintah. Ulangi dengan layar terkunci. Periksa tidak ada swipe di luar feed.
4. Tekan **Hentikan** dari notifikasi. Pastikan indikator mikrofon berhenti. Setelah itu uji lagi dengan earphone, speaker, dan mode pesawat memakai **Feed uji lokal** debug.
