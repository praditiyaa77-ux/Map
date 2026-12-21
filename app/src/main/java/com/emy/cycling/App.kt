package com.emy.cycling

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import org.osmdroid.config.Configuration as OsmConfig
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val cfg = OsmConfig.getInstance()
        cfg.load(this, getSharedPreferences("osm", MODE_PRIVATE))
        cfg.userAgentValue = packageName
        // Folder cache tile di penyimpanan khusus aplikasi (aman di Android 10+ / scoped storage).
        // Tanpa ini osmdroid mencoba menulis ke penyimpanan eksternal umum -> gagal/crash saat unduh offline.
        try {
            val base = File(getExternalFilesDir(null) ?: filesDir, "osmdroid").apply { mkdirs() }
            val tiles = File(base, "tiles").apply { mkdirs() }
            cfg.osmdroidBasePath = base
            cfg.osmdroidTileCache = tiles
        } catch (_: Exception) {
            val base = File(filesDir, "osmdroid").apply { mkdirs() }
            cfg.osmdroidBasePath = base
            cfg.osmdroidTileCache = File(base, "tiles").apply { mkdirs() }
        }
        // Tile yang diunduh tetap dianggap valid 30 hari agar peta offline tidak cepat kedaluwarsa.
        cfg.expirationOverrideDuration = 30L * 24 * 3600 * 1000
        AppCompatDelegate.setDefaultNightMode(themeMode(getSharedPreferences("emy", MODE_PRIVATE).getInt("theme", 0)))
        MusicPlayer.init(this)
    }
}

fun themeMode(i: Int) = when (i) {
    1 -> AppCompatDelegate.MODE_NIGHT_NO
    2 -> AppCompatDelegate.MODE_NIGHT_YES
    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}
