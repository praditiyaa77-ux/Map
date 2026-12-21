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
