package com.emy.cycling

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import org.osmdroid.config.Configuration as OsmConfig

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        OsmConfig.getInstance().load(this, getSharedPreferences("osm", MODE_PRIVATE))
        OsmConfig.getInstance().userAgentValue = packageName
        AppCompatDelegate.setDefaultNightMode(themeMode(getSharedPreferences("emy", MODE_PRIVATE).getInt("theme", 0)))
    }
}

fun themeMode(i: Int) = when (i) {
    1 -> AppCompatDelegate.MODE_NIGHT_NO
    2 -> AppCompatDelegate.MODE_NIGHT_YES
    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}
