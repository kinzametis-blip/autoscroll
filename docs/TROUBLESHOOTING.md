# Pemecahan masalah

| Gejala | Langkah |
| --- | --- |
| APK gagal terpasang | Gunakan APK dari build tepercaya. Periksa Android 8.0+ dan perangkat ARM64/x86_64. Bila sertifikat APK lama berbeda, copot build lama sebelum menginstal. Android akan menghapus pengaturan lokal. |
| Aksesibilitas terkunci setelah sideload | Dari Info aplikasi AutoScroll, buka menu ⋮ → **Izinkan setelan terbatas**, jika tersedia dan APK tepercaya. Kembali ke Aksesibilitas dan aktifkan AutoScroll. Jika diatur oleh kebijakan perangkat, minta pemilik/admin perangkat yang berwenang. [Panduan Android](https://support.google.com/android/answer/12623953) |
| Mikrofon gagal atau dijeda | Periksa izin dan tombol privasi mikrofon sistem. Tutup panggilan atau perekam lain. Buka ulang AutoScroll setelah izin dipulihkan. |
| Notifikasi tidak tampil | Izinkan notifikasi aplikasi dan channel **Sesi mikrofon**. Kontrol berhenti juga ada di dashboard AutoScroll dan pengelola layanan aktif Android bila tersedia. |
| Mendengarkan tetapi gestur tidak terjadi | Buka feed TikTok resmi layar penuh. Tutup keyboard, notification shade, dialog, dan mode split screen. Gunakan **Tes suara** untuk cek kategori perintah. |
| Suara dari video memicu gestur | Kecilkan volume speaker atau pakai earphone. Sistem pengenalan mendengar suara yang sampai ke mikrofon. |
| XOS menghentikan sesi terlalu cepat | Setelah gejala dapat direproduksi, periksa pengaturan baterai/background activity untuk AutoScroll. Nama menu bergantung pada versi XOS. Gunakan pengaturan yang sesuai untuk AutoScroll saja. Setelah layar mati, sesi diakhiri dengan sengaja. |

Jika ingin melaporkan kendala, salin **Diagnostik** serta catat versi Android/XOS, perintah, dan apa yang terlihat di layar. Audio dan transkrip tidak masuk ke diagnostik.
