# Arsitektur

**Android** · App `id.kinzametis.autoscroll` · min SDK 26 · compile dan target SDK 36 · ARM64 dan x86_64. Kotlin dan Compose Material 3 menangani UI. StateFlow dari proses yang berjalan melaporkan status aktual. Pengaturan kecil yang persisten disimpan melalui SharedPreferences.

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> STARTING: Izin dan Start
    STARTING --> WAITING: Model dan mic aktif
    STARTING --> ERROR: Gagal inisialisasi
    WAITING --> LISTENING: Feed valid
    LISTENING --> PAUSED: Jendela berubah
    PAUSED --> LISTENING: Feed kembali valid
    LISTENING --> RECOVERING: Capture gagal
    RECOVERING --> LISTENING: Capture pulih
    RECOVERING --> ERROR: Percobaan habis
    LISTENING --> STOPPING: Permintaan Stop
    WAITING --> STOPPING: Permintaan Stop
    PAUSED --> STOPPING: Permintaan Stop
    STOPPING --> IDLE: Resource dilepas
```

Start hanya dari Activity yang memiliki fokus. Foreground service mikrofon segera menampilkan notifikasi, lalu membuka model di dispatcher worker. AudioRecord 16 kHz PCM mono bekerja di dispatcher IO. Silero VAD memisahkan segmen ujaran dari senyap. Antrean maksimal dua segmen mempertahankan pekerjaan terbaru. Whisper Tiny multilingual INT8 membaca segmen final. Bila hasilnya tidak cocok, Dolphin Base CTC INT8 mencoba segmen yang sama dan hanya dapat menerima empat frasa Indonesia yang terdaftar. Keduanya menghasilkan maksimum satu keputusan per segmen. ASR diproses serial, dengan pemeriksaan kualitas durasi, RMS dan clipping, serta grammar perintah exact. Alur hanya memakai hasil final. Engine tidak mengekspos confidence terkalibrasi ke aplikasi.

Pembatas gesture memakai ID sesi, ID segmen, epoch jendela, waktu monotonic, cooldown 360 ms, TTL 1.650 ms, dan maksimal dua perintah. Guard dijalankan ulang sebelum dispatch, termasuk ketika transaksi sebelumnya selesai. STOP diterapkan langsung saat dikenali dan menghapus antrean. Swipe berlangsung 320 ms dengan callback atau timeout. Gesture gagal, dibatalkan, atau timeout dicatat tanpa retry.

Android mewajibkan kapabilitas konten untuk membaca daftar jendela interaktif. AutoScroll memakai tipe, batas, fokus dan identitas aplikasi dari root jendela. Tidak ada akses ke anak node, teks, screenshot, atau judul jendela. Guard memeriksa layar aktif dan terbuka, batas sistem, IME, jendela yang menutup jalur swipe, serta package resmi TikTok. Saat kondisi jendela tidak jelas, capture dijeda dan swipe ditolak. Pergantian capture membuang hasil dari sesi capture sebelumnya.

Saat capture gagal, jeda retry adalah 0,5 / 1 / 2 / 4 detik. Peristiwa layar mati, kehilangan aksesibilitas atau izin akan mengakhiri sesi. Callback lama tidak dapat menjalankan swipe pada sesi baru. Service memakai START_NOT_STICKY dan tanpa pemicu reboot.
