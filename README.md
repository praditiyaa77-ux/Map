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

## v1.5.0 — Katalog musik lengkap (multi-sumber)
YouTube tidak lagi bisa diputar andal (semua client ditolak: 403 / PO token / decipher gagal; yt-dlp pun dilaporkan kena 403). Diganti katalog gabungan, semua HTTPS biasa tanpa login:
1. **SoundCloud** — lagu penuh, katalog luas (remix, cover, artis lokal). `client_id` diambil dari web player, di-cache, dan diperbarui otomatis bila 401/403.
2. **Audius** — lagu penuh, musik independen, API publik.
3. **Deezer** — katalog arus utama (pop/Indonesia). API publiknya hanya cuplikan 30 dtk, jadi saat diputar app mencari versi penuhnya di SoundCloud (durasi ±6 dtk + judul/artis cocok); jika tidak ada, cuplikan 30 dtk yang diputar.
- Pencarian paralel; satu sumber gagal tidak menggagalkan yang lain. Pemutar coba ulang otomatis dan re-resolve URL SoundCloud yang kedaluwarsa.
- Catatan: SoundCloud memakai API web tidak resmi (melanggar ToS bila didistribusikan); untuk pemakaian pribadi. Bisa berhenti bekerja bila SoundCloud mengubah web player.

## v1.5.1
- **Peta berputar 360°**: peta otomatis berputar mengikuti arah gerak sepeda (arah jalan menghadap ke atas, seperti Google Maps), posisi Anda tampil sebagai panah. Putar manual dengan dua jari; rotasi otomatis ditahan 10 detik setelah itu. Tombol kompas (jarum merah = utara): ketuk untuk beralih mode ikut-arah / utara di atas, atau meluruskan peta ke utara bila diputar manual.
- **Nama jalan/kota** di bawah "Lokasi Anda" dan tujuan (reverse geocoding Nominatim, contoh: "Jl. Sudirman, Menteng, Jakarta Pusat"). Lokasi Anda diperbarui tiap pindah >= 120 m.
- **Tombol Lanjut**: saat dijeda manual maupun auto pause, tombol berubah menjadi LANJUT (berwarna aksen). Saat Auto pause aktif dan sepeda bergerak lagi, sistem dan tombol otomatis kembali berjalan (jeda manual lanjut setelah bergerak stabil >= 5 km/h). Menekan LANJUT secara manual menahan auto pause 15 detik.

## v1.5.2
- Moving time hanya bertambah saat kecepatan >= 2 km/h (waktu diam tidak lagi ikut terhitung, baik auto pause aktif maupun tidak).

## v1.6.0 — YouTube Music (WebView)
- Tab Musik kini menampilkan music.youtube.com di dalam aplikasi (`MusicWeb.kt`). Pemutar lama (SoundCloud/Audius/Deezer, ExoPlayer, notifikasi musik) dihapus.
- Lagu tetap jalan saat pindah tab. Putar di latar belakang / layar mati tidak dijamin (mengikuti aturan YouTube Music).
- Login akun Google dapat ditolak oleh Google di dalam WebView.

## v1.7.0
- Foreground service + MediaSession: notifikasi musik, kontrol lock screen/headset (`MusicService.kt`).
- Putar di latar belakang mengikuti akun YouTube Music (perlu login Premium).

## v1.8.0
- Pengaturan DNS: pintasan Private DNS sistem, dan Custom DNS (AdGuard, Google, Cloudflare, hostname sendiri) lewat VPN lokal + DNS-over-TLS (`DnsVpn.kt`).

## Rencana berikutnya
- Analisis AI dari performa bersepeda (tren, saran latihan).
