# Emy Cycling (Android, Kotlin)

Buka folder ini di Android Studio (Koala atau lebih baru, JDK 17) lalu Sync Gradle dan Run.
Fitur: dashboard GPS live, auto pause/resume, kalori, kompas, peta OpenStreetMap,
riwayat (SQLite), grafik kecepatan, statistik 7 hari/bulan, export GPX, tema terang/gelap,
Foreground Service agar tracking jalan saat layar mati. Tanpa server.

## Build via GitHub Actions
Push project ini ke GitHub (branch main). Buka tab Actions > "Build APK" > run terbaru,
lalu unduh artifact "EmyCycling-debug-apk" di bagian bawah halaman run.
Bisa juga dijalankan manual lewat tombol "Run workflow".

## v1.1
- Berat badan (menu "Berat") untuk estimasi kalori.
- "Peta offline": unduh tile OSM area sekitar peta yang terlihat (maks ±1500 tile).
- "Ikuti rute ini" di detail riwayat: rute tampil biru, ada jarak tersisa, arah, dan peringatan keluar jalur.

## v1.2 — Rute A ke T
- "Cari tujuan (T)" (nama tempat/alamat via Nominatim) atau tekan lama di peta, lalu pilih T atau A.
- A = lokasi saat ini (atau titik yang dipilih manual). Rute sepeda dihitung via OSRM (FOSSGIS), tampil sebagai garis biru.
- Saat bersepeda: instruksi belokan berikutnya + jarak, sisa jarak, estimasi waktu, hitung ulang otomatis jika keluar jalur >100 m.
- Butuh internet untuk mencari tempat dan menghitung rute (demo server publik, pemakaian wajar non-komersial).

## v1.3.0 — Desain baru
- Bottom navigation: Dashboard, Peta, Aktivitas, Pengaturan.
- Dashboard: speedometer busur, kartu statistik, status GPS, tombol Mulai/Pause/Finish (tanpa menu pengaturan).
- Peta: kotak rute ala Google Maps (A = ikon sepeda, T = pin merah, titik biru = posisi Anda), tukar A/T, cari tempat atau pilih di peta.
- Aktivitas: ringkasan bulanan (ring), grafik 7 hari, daftar aktivitas terbaru.
- Pengaturan: berat badan, target bulanan, auto pause, layar menyala, suara petunjuk, tema, peta offline.
- Suara petunjuk belokan (Text-to-Speech bahasa Indonesia).

## v1.4.0 — Musik & perbaikan GPS/peta
**Fitur baru: Streaming musik** (tab "Musik")
- Cari lagu lewat [YouTube.js](https://ytjs.dev) (`youtubei.js`, API InnerTube), putar audio dengan MediaPlayer, antrean otomatis, seek, kontrol di notifikasi, tetap jalan saat layar mati (foreground service `mediaPlayback`).
- YouTube.js dijalankan di WebView tersembunyi (`assets/yt.html`); semua request HTTP-nya dikerjakan native (`Yt.doFetch`), jadi tidak perlu server proxy seperti yang disyaratkan docs untuk browser. Shim `Platform.shim.eval` dipasang sesuai docs.
- Library dimuat dari jsDelivr saat runtime (butuh internet). Konstanta `Yt.VERSION` (Music.kt) default `latest`; **kunci ke versi tertentu** sebelum rilis.
- Catatan: ini API tidak resmi YouTube dan penggunaannya dapat melanggar Ketentuan Layanan YouTube; stream bisa berhenti bekerja jika YouTube mengubah sistemnya. Cocok untuk pemakaian pribadi, bukan distribusi publik.

**Perbaikan bug**
1. Force close saat unduh peta offline: callback osmdroid berjalan di thread latar tetapi memanggil `Toast` → crash. Sekarang semua UI lewat `runOnUiThread`, memakai `downloadAreaAsyncNoUI` + dialog progres sendiri (bisa dibatalkan), cache tile dipindah ke folder khusus aplikasi (aman untuk Android 10+), dan tile dianggap valid 30 hari.
2. & 3. Status GPS "idle/tidak aktif": status dulu hanya berubah saat tombol MULAI ditekan. Sekarang GPS dipantau selama aplikasi terbuka dan statusnya akurat: Izin lokasi / GPS mati / Mode hemat / Mencari / Active. Ketuk lencana GPS untuk memberi izin atau membuka pengaturan lokasi. Perbaikan juga: permintaan izin notifikasi yang ditolak tidak lagi membatalkan MULAI.
4. Tombol unduh peta offline kini ikon yang digambar jelas (sebelumnya karakter "↓" yang tampil seperti ",").
5. Tombol lokasi otomatis mencari posisi saat ini (fix terbaru, lokasi terakhir, lalu fix live pertama); juga otomatis berjalan saat aplikasi/tab Peta dibuka.

## v1.4.1
- Pemutar musik diganti ke Media3 ExoPlayer (error jelas, retry otomatis ke client InnerTube lain).
- Unduh peta offline memakai pengunduh tile sendiri (tanpa CacheManager osmdroid).

## v1.4.2
- Resolver audio mengumpulkan error semua client InnerTube, memeriksa playability_status, dan menambah client ANDROID_VR, TV_EMBEDDED, YTMUSIC_ANDROID.

## v1.4.3
- Seluruh rantai kegagalan (resolve + pemutaran per client, termasuk kode HTTP) ditampilkan di player.

## v1.4.4 — Perbaikan musik
- Sumber musik diganti dari YouTube (YouTube.js) ke **Audius** (API publik, tanpa login/API key). Semua client YouTube kini ditolak (HTTP 403 / butuh PO token / decipher gagal), jadi tidak bisa diperbaiki secara andal.
- Pencarian dan stream langsung via HTTPS (MP3) ke ExoPlayer; otomatis coba ulang bila node konten gagal. WebView dan `assets/yt.html` dihapus.
- Katalog Audius dominan musik independen (elektronik, hip-hop, lo-fi); lagu pop arus utama umumnya tidak ada.

## Rencana berikutnya
- Analisis AI dari performa bersepeda (tren, saran latihan).
